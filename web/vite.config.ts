import { defineConfig } from 'vite';
import { svelte } from '@sveltejs/vite-plugin-svelte';
import path from 'path';

export default defineConfig({
  plugins: [svelte()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, './src'),
    },
  },
  build: {
    outDir: 'dist',
    sourcemap: true,
  },
  server: {
    port: 5173,
    host: '0.0.0.0',
    open: false,
    allowedHosts: [
      'serverlocal',
      '100.122.163.25',
      '192.168.188.95',
    ],
  },
  publicDir: 'static',
});