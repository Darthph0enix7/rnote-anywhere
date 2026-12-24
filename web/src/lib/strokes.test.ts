import { describe, expect, it } from 'vitest';
import { hashSeed, mulberry32 } from './rand';
import { generateTileStrokes, tileSeed } from './strokes';

describe('mulberry32', () => {
  it('is deterministic for a given seed', () => {
    const a = mulberry32(42);
    const b = mulberry32(42);
    const seqA = Array.from({ length: 10 }, () => a.next());
    const seqB = Array.from({ length: 10 }, () => b.next());
    expect(seqA).toEqual(seqB);
  });

  it('produces values in [0, 1)', () => {
    const rng = mulberry32(7);
    for (let i = 0; i < 1000; i++) {
      const v = rng.next();
      expect(v).toBeGreaterThanOrEqual(0);
      expect(v).toBeLessThan(1);
    }
  });

  it('produces different sequences for different seeds', () => {
    expect(mulberry32(1).next()).not.toBe(mulberry32(2).next());
  });

  it('int stays within inclusive bounds', () => {
    const rng = mulberry32(99);
    for (let i = 0; i < 200; i++) {
      const v = rng.int(3, 5);
      expect(v).toBeGreaterThanOrEqual(3);
      expect(v).toBeLessThanOrEqual(5);
    }
  });

  it('hashSeed is stable', () => {
    expect(hashSeed('rnote')).toBe(hashSeed('rnote'));
    expect(hashSeed('rnote')).not.toBe(hashSeed('rnotf'));
  });
});

describe('generateTileStrokes', () => {
  const options = { seed: 1234, tileSize: 512, strokesPerTile: 6, samplesPerStroke: 40 };

  it('is deterministic for equal seeds', () => {
    expect(generateTileStrokes(options)).toEqual(generateTileStrokes(options));
  });

  it('differs for different seeds', () => {
    const a = generateTileStrokes(options);
    const b = generateTileStrokes({ ...options, seed: 5678 });
    expect(a).not.toEqual(b);
  });

  it('produces the requested number of strokes and samples', () => {
    const strokes = generateTileStrokes(options);
    expect(strokes).toHaveLength(options.strokesPerTile);
    for (const s of strokes) {
      expect(s.samples).toHaveLength(options.samplesPerStroke);
    }
  });

  it('keeps all samples inside the tile and widths positive', () => {
    const strokes = generateTileStrokes(options);
    for (const s of strokes) {
      for (const p of s.samples) {
        expect(p.x).toBeGreaterThanOrEqual(0);
        expect(p.x).toBeLessThanOrEqual(options.tileSize);
        expect(p.y).toBeGreaterThanOrEqual(0);
        expect(p.y).toBeLessThanOrEqual(options.tileSize);
        expect(p.w).toBeGreaterThan(0);
        expect(Number.isFinite(p.x)).toBe(true);
        expect(Number.isFinite(p.y)).toBe(true);
      }
    }
  });

  it('gives each tile a different seed', () => {
    expect(tileSeed(1, 0)).not.toBe(tileSeed(1, 1));
    expect(tileSeed(1, 0)).toBe(tileSeed(1, 0));
  });

  it('handles a single sample without NaN', () => {
    const strokes = generateTileStrokes({ ...options, strokesPerTile: 1, samplesPerStroke: 1 });
    expect(strokes[0]!.samples).toHaveLength(1);
    expect(Number.isFinite(strokes[0]!.samples[0]!.w)).toBe(true);
  });
});
