// Tile benchmark runner used by the probe page: main-thread run, worker run,
// and the 30-tile on-screen step. Keeps pure logic in ../lib.

import { generateTileStrokes, tileSeed, type SyntheticStroke } from '../lib/strokes';
import { drawTile, type Ctx2D } from '../lib/tiles';
import type { Percentiles } from '../lib/stats';
import { summarize } from '../lib/stats';
import type { TileBenchmarkResult } from '../lib/report';
import type { TileBenchWorkerMessage } from './probe-globals';

export const TILE_SIZE = 512;
export const BENCH_TILES = 12;
export const BENCH_STROKES_PER_TILE = 24;
export const BENCH_SAMPLES_PER_STROKE = 64;
export const BENCH_SEED = 0x517cc1b7;
export const ON_SCREEN_TILES = 30;

export interface TileBenchParams {
  tiles: number;
  strokesPerTile: number;
  samplesPerStroke: number;
  seed: number;
  batches: number;
}

export function defaultBenchParams(): TileBenchParams {
  return {
    tiles: BENCH_TILES,
    strokesPerTile: BENCH_STROKES_PER_TILE,
    samplesPerStroke: BENCH_SAMPLES_PER_STROKE,
    seed: BENCH_SEED,
    batches: 4,
  };
}

/** Yield to the event loop so the page stays responsive between batches. */
export function yieldToPage(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, 0));
}

/**
 * Draw `tiles` tiles on the main thread into an OffscreenCanvas (or a
 * detached canvas element when the worker API is missing) and return the
 * per-tile timings in ms. Yields between batches.
 */
export async function runMainThreadBench(
  params: TileBenchParams,
  progress?: (done: number, total: number) => void,
): Promise<{ samples: number[]; totalMs: number }> {
  let canvas: OffscreenCanvas | HTMLCanvasElement;
  if (typeof OffscreenCanvas !== 'undefined') {
    canvas = new OffscreenCanvas(TILE_SIZE, TILE_SIZE);
  } else {
    canvas = document.createElement('canvas');
    canvas.width = TILE_SIZE;
    canvas.height = TILE_SIZE;
  }
  const ctx = canvas.getContext('2d') as unknown as Ctx2D | null;
  if (!ctx) throw new Error('main thread: no 2D context');

  const samples: number[] = [];
  const totalStart = performance.now();
  const batchSize = Math.max(1, Math.ceil(params.tiles / params.batches));
  for (let t = 0; t < params.tiles; t++) {
    const strokes = generateTileStrokes({
      seed: tileSeed(params.seed, t),
      tileSize: TILE_SIZE,
      strokesPerTile: params.strokesPerTile,
      samplesPerStroke: params.samplesPerStroke,
    });
    const start = performance.now();
    drawTile(ctx, TILE_SIZE, strokes);
    // Force rasterisation to complete before stopping the clock.
    ctx.getImageData?.(0, 0, 1, 1);
    samples.push(performance.now() - start);
    if ((t + 1) % batchSize === 0) {
      progress?.(t + 1, params.tiles);
      await yieldToPage();
    }
  }
  return { samples, totalMs: performance.now() - totalStart };
}

/** Run the same benchmark in a module worker. Resolves to null when unavailable. */
export async function runWorkerBench(
  params: TileBenchParams,
  onProgress?: (done: number, total: number) => void,
): Promise<{ samples: number[]; totalMs: number } | { unavailable: string }> {
  if (typeof Worker === 'undefined' || typeof OffscreenCanvas === 'undefined') {
    return { unavailable: 'Worker or OffscreenCanvas is not available in this browser' };
  }
  let worker: Worker;
  try {
    worker = new Worker(new URL('./tile-worker.ts', import.meta.url), { type: 'module' });
  } catch (err) {
    return { unavailable: `could not start worker: ${String(err)}` };
  }

  return new Promise((resolve) => {
    let settled = false;
    const finish = (value: { samples: number[]; totalMs: number } | { unavailable: string }) => {
      if (settled) return;
      settled = true;
      worker.terminate();
      resolve(value);
    };
    worker.onmessage = (event: MessageEvent<TileBenchWorkerMessage>) => {
      const msg = event.data;
      if (msg.type === 'timings') {
        finish({ samples: msg.samples, totalMs: msg.totalMs });
      } else if (msg.type === 'unavailable') {
        finish({ unavailable: msg.note });
      }
    };
    worker.onerror = (event) => {
      finish({ unavailable: `worker error: ${event.message || 'unknown'}` });
    };
    worker.postMessage({
      type: 'bench',
      seed: params.seed,
      tiles: params.tiles,
      strokesPerTile: params.strokesPerTile,
      samplesPerStroke: params.samplesPerStroke,
      tileSize: TILE_SIZE,
      batches: params.batches,
    });
    onProgress?.(0, params.tiles);
  });
}

/**
 * Put 30 tiles on screen: the real document canvas is the target, so this
 * includes the drawImage blit and the compositor present. The strokes
 * themselves are pre-generated so this times placing tiles, not ink.
 */
export async function runOnScreen30(
  target: HTMLCanvasElement,
  totalTiles = ON_SCREEN_TILES,
): Promise<{ ms: number | null; method: string }> {
  try {
    const ctx = target.getContext('2d');
    if (!ctx) return { ms: null, method: 'not available: no 2D context' };
    const cols = Math.ceil(Math.sqrt(totalTiles));
    const rows = Math.ceil(totalTiles / cols);

    // Pre-render the tiles to bitmaps so this step measures placement only.
    const bitmaps: Array<ImageBitmap | HTMLCanvasElement> = [];
    const source = document.createElement('canvas');
    source.width = TILE_SIZE;
    source.height = TILE_SIZE;
    const sctx = source.getContext('2d');
    if (!sctx) return { ms: null, method: 'not available: no source 2D context' };

    for (let t = 0; t < totalTiles; t++) {
      const strokes: SyntheticStroke[] = generateTileStrokes({
        seed: tileSeed(BENCH_SEED, t),
        tileSize: TILE_SIZE,
        strokesPerTile: BENCH_STROKES_PER_TILE,
        samplesPerStroke: BENCH_SAMPLES_PER_STROKE,
      });
      sctx.clearRect(0, 0, TILE_SIZE, TILE_SIZE);
      drawTile(sctx as unknown as Ctx2D, TILE_SIZE, strokes);
      if (typeof createImageBitmap === 'function') {
        bitmaps.push(await createImageBitmap(source));
      } else {
        const copy = document.createElement('canvas');
        copy.width = TILE_SIZE;
        copy.height = TILE_SIZE;
        copy.getContext('2d')?.drawImage(source, 0, 0);
        bitmaps.push(copy);
      }
      if ((t + 1) % 6 === 0) await yieldToPage();
    }

    // Fit all tiles into the target canvas at whatever scale keeps them visible.
    const scale = Math.min(target.width / (cols * TILE_SIZE), target.height / (rows * TILE_SIZE), 1);
    const tileW = TILE_SIZE * scale;
    const tileH = TILE_SIZE * scale;
    const offsetX = (target.width - cols * tileW) / 2;
    const offsetY = (target.height - rows * tileH) / 2;

    ctx.clearRect(0, 0, target.width, target.height);
    const start = performance.now();
    for (let t = 0; t < totalTiles; t++) {
      const col = t % cols;
      const row = Math.floor(t / cols);
      const img = bitmaps[t]!;
      ctx.drawImage(img as CanvasImageSource, offsetX + col * tileW, offsetY + row * tileH, tileW, tileH);
    }
    await new Promise<void>((resolve) => requestAnimationFrame(() => resolve()));
    const ms = performance.now() - start;

    if (typeof ImageBitmap !== 'undefined') {
      for (const b of bitmaps) if (b instanceof ImageBitmap) b.close();
    }
    return { ms, method: `drawImage x${totalTiles} on a visible canvas, scaled to fit, then one animation frame` };
  } catch (err) {
    return { ms: null, method: `not available: ${String(err)}` };
  }
}

/** Run the full benchmark and assemble the report section. */
export async function runTileBenchmark(
  onScreenCanvas: HTMLCanvasElement,
  onProgress?: (stage: string, done: number, total: number) => void,
): Promise<TileBenchmarkResult> {
  const params = defaultBenchParams();
  onProgress?.('main thread', 0, params.tiles);
  const main = await runMainThreadBench(params, (d, t) => onProgress?.('main thread', d, t));

  onProgress?.('worker', 0, params.tiles);
  const workerResult = await runWorkerBench(params, (d, t) => onProgress?.('worker', d, t));

  onProgress?.('on screen', 0, ON_SCREEN_TILES);
  const onScreen = await runOnScreen30(onScreenCanvas);

  const mainMs: Percentiles = summarize(main.samples);
  let worker: TileBenchmarkResult['worker'];
  if ('unavailable' in workerResult) {
    worker = {
      msPerTile: summarize([]),
      totalMs: 0,
      tiles: params.tiles,
      strokesPerTile: params.strokesPerTile,
      samplesPerStroke: params.samplesPerStroke,
      available: false,
      note: workerResult.unavailable,
    };
  } else {
    worker = {
      msPerTile: summarize(workerResult.samples),
      totalMs: workerResult.totalMs,
      tiles: params.tiles,
      strokesPerTile: params.strokesPerTile,
      samplesPerStroke: params.samplesPerStroke,
      available: true,
    };
  }

  return {
    mainThread: {
      msPerTile: roundAll(mainMs),
      totalMs: main.totalMs,
      tiles: params.tiles,
      strokesPerTile: params.strokesPerTile,
      samplesPerStroke: params.samplesPerStroke,
    },
    worker: { ...worker, msPerTile: roundAll(worker.msPerTile) },
    onScreen30: onScreen,
    tileSize: TILE_SIZE,
    seed: params.seed,
  };
}

function roundAll(s: Percentiles): Percentiles {
  const r = (v: number | null) => (v === null ? null : Math.round(v * 1000) / 1000);
  return { count: s.count, min: r(s.min), median: r(s.median), p95: r(s.p95), max: r(s.max), mean: r(s.mean) };
}
