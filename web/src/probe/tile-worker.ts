/// <reference lib="webworker" />
// Tile benchmark worker: draws the same seeded strokes as the main-thread run
// into 512x512 tiles with OffscreenCanvas 2D and reports per-tile timings.

import { generateTileStrokes, tileSeed } from '../lib/strokes';
import { drawTile, type Ctx2D } from '../lib/tiles';
import type { TileBenchDone, TileBenchRequest, TileBenchTimings } from './probe-globals';

const scope = self as unknown as DedicatedWorkerGlobalScope;

scope.onmessage = (event: MessageEvent<TileBenchRequest>) => {
  const req = event.data;
  if (!req || req.type !== 'bench') return;

  try {
    if (typeof OffscreenCanvas === 'undefined') {
      scope.postMessage({ type: 'unavailable', note: 'OffscreenCanvas is not defined in this worker' });
      return;
    }
    const canvas = new OffscreenCanvas(req.tileSize, req.tileSize);
    const ctx = canvas.getContext('2d') as unknown as Ctx2D | null;
    if (!ctx) {
      scope.postMessage({ type: 'unavailable', note: 'OffscreenCanvas did not give a 2D context' });
      return;
    }

    const samples: number[] = [];
    const totalStart = performance.now();
    let drawMs = 0;

    for (let t = 0; t < req.tiles; t++) {
      const strokes = generateTileStrokes({
        seed: tileSeed(req.seed, t),
        tileSize: req.tileSize,
        strokesPerTile: req.strokesPerTile,
        samplesPerStroke: req.samplesPerStroke,
      });
      const start = performance.now();
      drawTile(ctx, req.tileSize, strokes);
      // Force the rasterisation to complete before stopping the clock.
      const paintStart = performance.now();
      drawMs += paintStart - start;
      // getImageData is the canvas flush in workers without commit().
      ctx.getImageData?.(0, 0, 1, 1);
      samples.push(performance.now() - start);
    }

    const timings: TileBenchTimings = {
      type: 'timings',
      samples,
      totalMs: performance.now() - totalStart,
      drawMs,
    };
    scope.postMessage(timings);
    const done: TileBenchDone = { type: 'done' };
    scope.postMessage(done);
  } catch (err) {
    scope.postMessage({ type: 'unavailable', note: String(err) });
  }
};
