import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { defineConfig } from 'vitest/config';
import { svelte } from '@sveltejs/vite-plugin-svelte';

/** The port of the dev and preview servers. Set RNOTE_WEB_PORT to change it. */
export const PORT = Number(process.env.RNOTE_WEB_PORT ?? 8231);

const server = {
  host: '0.0.0.0',
  port: PORT,
  strictPort: true,
  // the interface may be opened through a proxy on a private hostname
  allowedHosts: true,
};

const rootDir = fileURLToPath(new URL('.', import.meta.url));

export default defineConfig({
  plugins: [svelte()],
  server: { ...server },
  preview: { ...server },
  build: {
    rollupOptions: {
      input: {
        index: resolve(rootDir, 'index.html'),
        probe: resolve(rootDir, 'probe.html'),
      },
    },
  },
  test: {
    include: ['src/**/*.test.ts'],
    exclude: ['e2e/**', 'node_modules/**', 'dist/**'],
    environment: 'node',
  },
});
