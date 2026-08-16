import { describe, it, expect, vi, beforeAll } from 'vitest';
import {
  prepareSamples,
  renderDryRake,
  renderCharcoal,
  renderRoughBristle,
  renderSumiRake,
  renderHull,
  renderTexturedPrototype,
  type TexturedPrototypeKind,
} from './texturedPrototypes';
import { brushStore, currentLineCap } from '@/store/brushStore';
import type { PenPath } from '@/types/rnote';

beforeAll(() => {
  if (typeof globalThis.Path2D === 'undefined') {
    class MockPath2D {
      moveTo = vi.fn();
      lineTo = vi.fn();
      closePath = vi.fn();
      arc = vi.fn();
    }
    (globalThis as unknown as { Path2D: typeof MockPath2D }).Path2D = MockPath2D;
  }
  if (typeof globalThis.document === 'undefined') {
    (globalThis as unknown as { document: unknown }).document = {
      createElement: (tag: string) => {
        if (tag === 'canvas') {
          return {
            width: 128,
            height: 128,
            getContext: () => ({
              fillStyle: '',
              globalCompositeOperation: 'source-over',
              fillRect: vi.fn(),
              beginPath: vi.fn(),
              arc: vi.fn(),
              fill: vi.fn(),
            }),
          };
        }
        return {};
      },
    };
  }
});

describe('Textured Prototypes - Absolute Arc-Length Sampling (Zero-Jitter Invariant)', () => {
  it('freezes historical samples 0..k as new points are appended', () => {
    // Initial short stroke
    const initialPath: PenPath = {
      start: { pos: [100, 100], pressure: 0.5 },
      segments: [
        { lineto: { end: { pos: [150, 100], pressure: 0.6 } } },
        { lineto: { end: { pos: [200, 120], pressure: 0.7 } } },
      ],
    };

    const arcStep = 5.0;
    const samples1 = prepareSamples(initialPath, 8, 'linear', arcStep);
    expect(samples1.length).toBeGreaterThan(2);

    // Extended stroke (simulating subsequent pointer move events)
    const extendedPath: PenPath = {
      start: { pos: [100, 100], pressure: 0.5 },
      segments: [
        { lineto: { end: { pos: [150, 100], pressure: 0.6 } } },
        { lineto: { end: { pos: [200, 120], pressure: 0.7 } } },
        { lineto: { end: { pos: [260, 150], pressure: 0.8 } } },
        { lineto: { end: { pos: [320, 200], pressure: 0.9 } } },
      ],
    };

    const samples2 = prepareSamples(extendedPath, 8, 'linear', arcStep);
    expect(samples2.length).toBeGreaterThan(samples1.length);

    // The first N-1 samples (the fixed arc-length points up to initial length) must match exactly
    const frozenCount = samples1.length - 1; // Exclude the tail point of the initial stroke
    for (let i = 0; i < frozenCount; i++) {
      expect(samples2[i].pos.x).toBeCloseTo(samples1[i].pos.x, 6);
      expect(samples2[i].pos.y).toBeCloseTo(samples1[i].pos.y, 6);
      expect(samples2[i].width).toBeCloseTo(samples1[i].width, 6);
    }
  });

  it('handles short strokes without NaN or crashes', () => {
    const tinyPath: PenPath = {
      start: { pos: [50, 50], pressure: 0.5 },
      segments: [
        { lineto: { end: { pos: [50.2, 50.1], pressure: 0.5 } } },
      ],
    };

    const samples = prepareSamples(tinyPath, 6, 'const', 4);
    expect(samples.length).toBeGreaterThanOrEqual(2);
    expect(Number.isFinite(samples[0].pos.x)).toBe(true);
    expect(Number.isFinite(samples[1].pos.x)).toBe(true);
  });

  it('handles cubic bezier curves smoothly', () => {
    const bezierPath: PenPath = {
      start: { pos: [0, 0], pressure: 0.5 },
      segments: [
        {
          cubbezto: {
            cp1: [50, 100],
            cp2: [150, 100],
            end: { pos: [200, 0], pressure: 0.8 },
          },
        },
      ],
    };

    const samples = prepareSamples(bezierPath, 10, 'linear', 5);
    expect(samples.length).toBeGreaterThan(10);
    for (const s of samples) {
      expect(Number.isFinite(s.pos.x)).toBe(true);
      expect(Number.isFinite(s.pos.y)).toBe(true);
      expect(s.width).toBeGreaterThan(0);
    }
  });
});

describe('Textured Prototypes - Renderers & Dispatcher', () => {
  function createMockCtx(): CanvasRenderingContext2D {
    return {
      save: vi.fn(),
      restore: vi.fn(),
      translate: vi.fn(),
      rotate: vi.fn(),
      scale: vi.fn(),
      beginPath: vi.fn(),
      closePath: vi.fn(),
      moveTo: vi.fn(),
      lineTo: vi.fn(),
      arc: vi.fn(),
      stroke: vi.fn(),
      fill: vi.fn(),
      fillRect: vi.fn(),
      drawImage: vi.fn(),
      lineCap: 'round',
      lineJoin: 'round',
      lineWidth: 1,
      strokeStyle: '#000',
      fillStyle: '#000',
      globalCompositeOperation: 'source-over',
    } as unknown as CanvasRenderingContext2D;
  }

  const samplePath: PenPath = {
    start: { pos: [100, 100], pressure: 0.5 },
    segments: [
      { lineto: { end: { pos: [160, 120], pressure: 0.7 } } },
      { lineto: { end: { pos: [220, 150], pressure: 0.9 } } },
    ],
  };

  const sampleOpts = {
    stroke_width: 8,
    stroke_color: { r: 0.2, g: 0.4, b: 0.8, a: 0.9 },
    seed: 42,
  };

  it('renders dryrake variant without throwing', () => {
    const ctx = createMockCtx();
    expect(() => renderDryRake(ctx, samplePath, sampleOpts)).not.toThrow();
  });

  it('renders charcoal variant without throwing', () => {
    const ctx = createMockCtx();
    expect(() => renderCharcoal(ctx, samplePath, sampleOpts)).not.toThrow();
  });

  it('renders roughbristle variant with lineCap=rounded and lineCap=straight', () => {
    const ctxRound = createMockCtx();
    renderRoughBristle(ctxRound, samplePath, { ...sampleOpts, line_cap: 'rounded' });
    expect(ctxRound.lineCap).toBe('round');
    expect(ctxRound.stroke).toHaveBeenCalledTimes(3); // 3-tier Path2D batching: Outer, Mid, Core

    const ctxStraight = createMockCtx();
    renderRoughBristle(ctxStraight, samplePath, { ...sampleOpts, line_cap: 'straight' });
    expect(ctxStraight.lineCap).toBe('butt');
    expect(ctxStraight.stroke).toHaveBeenCalledTimes(3);
  });

  it('renders sumirake variant without throwing', () => {
    const ctx = createMockCtx();
    expect(() => renderSumiRake(ctx, samplePath, sampleOpts)).not.toThrow();
  });

  it('renders hull variant without throwing', () => {
    const ctx = createMockCtx();
    expect(() => renderHull(ctx, samplePath, sampleOpts)).not.toThrow();
  });

  it('dispatches all variants and legacy aliases cleanly', () => {
    const ctx = createMockCtx();
    const kinds: TexturedPrototypeKind[] = [
      'dryrake',
      'charcoal',
      'roughbristle',
      'sumirake',
      'hull',
      'sprite',
      'bristles',
      'drybrush',
      'chalk',
      'rake',
      'corefringe',
      'grain',
    ];

    for (const kind of kinds) {
      expect(() => renderTexturedPrototype(ctx, samplePath, sampleOpts, kind)).not.toThrow();
    }
  });

  it('verifies brushStore textured defaults and lineCap helper', () => {
    const state = brushStore.getState();
    expect(state.texturedPrototype).toBe('roughbristle');
    expect(state.texturedLineCap).toBe('rounded');

    expect(currentLineCap({ ...state, brushStyle: 'marker' })).toBe('rounded');
    expect(currentLineCap({ ...state, brushStyle: 'solid' })).toBe('rounded');
    expect(currentLineCap({ ...state, brushStyle: 'textured' })).toBe('rounded');
    expect(currentLineCap({ ...state, brushStyle: 'textured', texturedLineCap: 'straight' })).toBe('straight');
  });
});
