import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { defineConfig } from 'vitest/config';
import { svelte } from '@sveltejs/vite-plugin-svelte';

/**
 * Allowed hostnames for the dev and preview servers. The dev server is opened
 * either directly on the LAN/Tailscale IP or through the HTTPS proxy on port
 * 8230 of serverlocal.pike-acrux.ts.net, which forwards to port 8231 here.
 */
export const ALLOWED_HOSTS = [
  'serverlocal',
  'serverlocal.pike-acrux.ts.net',
  '192.168.188.95',
  '100.122.163.25',
];

export const PORT = 8231;
export const PROXY_PORT = 8230;
export const HTTPS_PROXY_HOST = 'serverlocal.pike-acrux.ts.net';

const server = {
  host: '0.0.0.0',
  port: PORT,
  strictPort: true,
  allowedHosts: ALLOWED_HOSTS,
  // Hot reload goes through the HTTPS proxy on port 8230: the client connects
  // with wss://<proxy host>:8230, so the HMR websocket must use that port and
  // the server must accept the proxy's Host header (hence allowedHosts).
  hmr: {
    protocol: 'wss' as const,
    host: HTTPS_PROXY_HOST,
    clientPort: PROXY_PORT,
  },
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
