import { describe, expect, it } from 'vitest';
import { GAP, overviewLayout } from './overview-layout';

describe('cards of the tab overview', () => {
  it('has the sizes of desktop', () => {
    expect(overviewLayout(1270, 798, 890 / 704, 2)).toEqual({ cardW: 400, cardH: 316, cols: 2 });
  });
  it('fits every window', () => {
    for (const [w, h] of [[1280, 805], [800, 1280], [390, 844], [1920, 1080]] as const) {
      for (const count of [1, 2, 3, 6, 12, 30]) {
        const { cardW, cardH, cols } = overviewLayout(w, h, w / (h - 90), count);
        expect(cols * cardW + (cols - 1) * GAP).toBeLessThanOrEqual(w - 40);
        expect(cardW).toBeGreaterThanOrEqual(160);
        expect(cardW / cardH).toBeGreaterThan(0.79);
      }
    }
  });
  it('has two columns on phones', () => expect(overviewLayout(390, 844, 0.5, 6).cols).toBe(2));
});
