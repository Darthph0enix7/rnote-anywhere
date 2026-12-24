import { beforeAll, describe, expect, it } from 'vitest';
import { multiples } from './background';
import { cssColor, decode } from './replay';
import { intersects, TILE, tileRange } from './renderer';
import { unpremultiply } from './resources';

beforeAll(() => {
  // Node has no canvas. Record the calls instead.
  class FakePath {
    calls: unknown[][] = [];
    moveTo = (...a: number[]) => this.calls.push(['M', ...a]);
    lineTo = (...a: number[]) => this.calls.push(['L', ...a]);
    quadraticCurveTo = (...a: number[]) => this.calls.push(['Q', ...a]);
    bezierCurveTo = (...a: number[]) => this.calls.push(['C', ...a]);
    closePath = () => this.calls.push(['Z']);
  }
  (globalThis as Record<string, unknown>)['Path2D'] = FakePath;
});

describe('drawing protocol', () => {
  it('reads the byte order the engine writes', () => {
    expect(cssColor(0xff000080)).toBe('rgba(255, 0, 0, 0.5019607843137255)');
  });

  it('decodes a fill and its area', () => {
    const list = decode(new Float64Array([4, 255, 0, 3, 0, 1, 2, 1, 5, 6, 4]));
    expect(list.steps).toHaveLength(1);
    expect(list.box).toEqual({ x0: 1, y0: 2, x1: 5, y1: 6 });
  });

  it('includes the line width in the area of a stroke', () => {
    const list = decode(new Float64Array([5, 255, 2, 1, 1, 10, 0, 0, 2, 0, 0, 0, 1, 10, 0]));
    expect(list.box).toEqual({ x0: -2, y0: -2, x1: 12, y1: 2 });
  });

  it('does not claim to know the area after a transform', () => {
    expect(decode(new Float64Array([2, 1, 0, 0, 1, 5, 5])).box).toBeNull();
  });

  it('rejects damaged data', () => {
    expect(() => decode(new Float64Array([99]))).toThrow();
    expect(() => decode(new Float64Array([4, 255]))).toThrow();
  });
});

describe('tiles', () => {
  it('covers an area exactly', () => {
    expect(tileRange({ x0: 0, y0: 0, x1: TILE, y1: TILE }, 1)).toEqual({ col0: 0, row0: 0, col1: 0, row1: 0 });
    expect(tileRange({ x0: -1, y0: 0, x1: TILE + 1, y1: 1 }, 1)).toEqual({ col0: -1, row0: 0, col1: 1, row1: 0 });
    expect(tileRange({ x0: 0, y0: 0, x1: TILE, y1: 1 }, 2)).toMatchObject({ col0: 0, col1: 1 });
  });

  it('does not count touching edges as overlap', () => {
    const a = { x0: 0, y0: 0, x1: 1, y1: 1 };
    expect(intersects(a, { x0: 1, y0: 0, x1: 2, y1: 1 })).toBe(false);
    expect(intersects(a, { x0: 0.9, y0: 0.9, x1: 2, y1: 2 })).toBe(true);
  });
});

describe('patterns', () => {
  it('are anchored at the document origin, also for negative positions', () => {
    expect(multiples(-33, 33, 32, 1)).toEqual([-64, -32, 0, 32]);
  });
});

describe('strokes with resources', () => {
  it('restores straight alpha', () => {
    expect([...unpremultiply(new Uint8Array([64, 0, 128, 128, 9, 9, 9, 0]))]).toEqual([128, 0, 255, 128, 0, 0, 0, 0]);
  });
});
