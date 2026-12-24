// Seeded synthetic variable-width stroke generator for the tile benchmark.
// Pure logic: no DOM, no Canvas. Used identically on the main thread and in
// the tile worker so the two runs draw the same strokes.

import { mulberry32 } from './rand';

export interface StrokeSample {
  /** Position inside the tile, 0..tileSize. */
  x: number;
  y: number;
  /** Pen width in pixels at this sample. */
  w: number;
}

export interface SyntheticStroke {
  samples: StrokeSample[];
}

export interface StrokeGenOptions {
  seed: number;
  tileSize: number;
  strokesPerTile: number;
  samplesPerStroke: number;
}

/**
 * Generate a fixed, seeded set of curved synthetic strokes inside one tile.
 * Each stroke is a wandering polyline with smooth random curvature and a
 * pressure-like width profile (thin ends, thicker middle, plus jitter).
 * The same options always yield identical output.
 */
export function generateTileStrokes(options: StrokeGenOptions): SyntheticStroke[] {
  const { seed, tileSize, strokesPerTile, samplesPerStroke } = options;
  const rng = mulberry32(seed);
  const strokes: SyntheticStroke[] = [];
  const pad = 8;

  for (let s = 0; s < strokesPerTile; s++) {
    // Start somewhere inside the tile, with a random direction and curvature
    // that drifts along the stroke.
    let x = rng.range(pad, tileSize - pad);
    let y = rng.range(pad, tileSize - pad);
    let angle = rng.range(0, Math.PI * 2);
    let turn = rng.range(-0.35, 0.35);
    const step = rng.range(tileSize * 0.012, tileSize * 0.03);
    const baseWidth = rng.range(tileSize * 0.006, tileSize * 0.022);
    const widthProfile = rng.range(0.35, 0.9);
    const samples: StrokeSample[] = [];

    for (let i = 0; i < samplesPerStroke; i++) {
      const t = samplesPerStroke <= 1 ? 0 : i / (samplesPerStroke - 1);
      // Width: thin at ends, full in the middle, with a little noise.
      const bell = Math.sin(Math.PI * t);
      const w = Math.max(0.5, baseWidth * (1 - widthProfile + widthProfile * bell) + rng.gaussian() * baseWidth * 0.12);
      samples.push({ x, y, w });

      turn += rng.range(-0.06, 0.06);
      turn = Math.max(-0.45, Math.min(0.45, turn));
      angle += turn;
      x += Math.cos(angle) * step;
      y += Math.sin(angle) * step;

      // Reflect off the tile edges so strokes stay inside.
      if (x < pad) {
        x = pad + (pad - x);
        angle = Math.PI - angle;
      } else if (x > tileSize - pad) {
        x = tileSize - pad - (x - (tileSize - pad));
        angle = Math.PI - angle;
      }
      if (y < pad) {
        y = pad + (pad - y);
        angle = -angle;
      } else if (y > tileSize - pad) {
        y = tileSize - pad - (y - (tileSize - pad));
        angle = -angle;
      }
    }
    strokes.push({ samples });
  }
  return strokes;
}

/** Deterministic seed for tile `i` of a benchmark run. */
export function tileSeed(baseSeed: number, tileIndex: number): number {
  // Multiply by an odd constant and add, keeping 32-bit unsigned.
  return (Math.imul(baseSeed >>> 0, 0x9e3779b1) + Math.imul(tileIndex + 1, 0x85ebca6b)) >>> 0;
}
