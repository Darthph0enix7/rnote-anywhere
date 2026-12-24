import { describe, expect, it } from 'vitest';
import { generateTileStrokes } from './strokes';
import { drawTile, drawVariableWidthStroke, type Ctx2D } from './tiles';

/** Recording fake context that captures calls as strings. */
function fakeContext(): { ctx: Ctx2D; calls: string[] } {
  const calls: string[] = [];
  const record = (name: string) => (...args: unknown[]) => {
    calls.push(`${name}(${args.map((a) => (typeof a === 'number' ? a.toFixed(1) : String(a))).join(',')})`);
  };
  const ctx = {
    save: record('save'),
    restore: record('restore'),
    beginPath: record('beginPath'),
    moveTo: record('moveTo'),
    lineTo: record('lineTo'),
    quadraticCurveTo: record('quadraticCurveTo'),
    closePath: record('closePath'),
    fill: record('fill'),
    arc: record('arc'),
    clearRect: record('clearRect'),
    fillStyle: '#000',
    globalAlpha: 1,
  } as unknown as Ctx2D;
  return { ctx, calls };
}

describe('drawVariableWidthStroke', () => {
  it('does nothing for an empty stroke', () => {
    const { ctx, calls } = fakeContext();
    drawVariableWidthStroke(ctx, { samples: [] }, '#000');
    expect(calls).toEqual([]);
  });

  it('fills a dot for a single sample', () => {
    const { ctx, calls } = fakeContext();
    drawVariableWidthStroke(ctx, { samples: [{ x: 10, y: 20, w: 4 }] }, '#000');
    expect(calls).toEqual(['beginPath()', 'arc(10.0,20.0,2.0,0.0,6.3)', 'closePath()', 'fill()']);
  });

  it('builds one closed filled path for a multi-sample stroke', () => {
    const strokes = generateTileStrokes({ seed: 3, tileSize: 512, strokesPerTile: 1, samplesPerStroke: 12 });
    const { ctx, calls } = fakeContext();
    drawVariableWidthStroke(ctx, strokes[0]!, '#123456');
    expect(calls.filter((c) => c === 'fill()')).toHaveLength(1);
    expect(calls.filter((c) => c === 'closePath()')).toHaveLength(1);
    expect(calls.some((c) => c.startsWith('quadraticCurveTo('))).toBe(true);
    expect(calls.filter((c) => c.startsWith('arc('))).toHaveLength(2);
  });
});

describe('drawTile', () => {
  it('clears the tile and fills every stroke', () => {
    const strokes = generateTileStrokes({ seed: 5, tileSize: 512, strokesPerTile: 4, samplesPerStroke: 10 });
    const { ctx, calls } = fakeContext();
    drawTile(ctx, 512, strokes);
    expect(calls[0]).toBe('clearRect(0.0,0.0,512.0,512.0)');
    expect(calls.filter((c) => c === 'fill()')).toHaveLength(4);
    expect(calls.filter((c) => c === 'save()')).toHaveLength(1);
    expect(calls.filter((c) => c === 'restore()')).toHaveLength(1);
  });
});
