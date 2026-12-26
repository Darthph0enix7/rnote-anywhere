import { describe, expect, it } from 'vitest';
import { spring, tabEase } from './motion';

describe('easing', () => {
  it.each([['spring', spring], ['tabEase', tabEase]] as const)('%s goes from 0 to 1 without going back', (_, ease) => {
    expect([ease(0), ease(1)]).toEqual([0, 1]);
    for (let i = 1; i <= 100; i += 1) expect(ease(i / 100)).toBeGreaterThanOrEqual(ease((i - 1) / 100));
  });
  it('has settled at the end', () => expect(spring(0.99)).toBeGreaterThan(0.998));
  it('matches the CSS curve', () => expect(tabEase(0.5)).toBeCloseTo(0.8024, 3));
});
