import { describe, expect, it } from 'vitest';
import { mean, percentile, RateCounter, round, roundSummary, summarize } from './stats';

describe('percentile', () => {
  it('returns null for empty input', () => {
    expect(percentile([], 50)).toBeNull();
  });

  it('interpolates between neighbours', () => {
    const sorted = [10, 20, 30, 40];
    expect(percentile(sorted, 0)).toBe(10);
    expect(percentile(sorted, 50)).toBe(25);
    expect(percentile(sorted, 100)).toBe(40);
    expect(percentile(sorted, 25)).toBe(17.5);
  });

  it('handles a single value', () => {
    expect(percentile([7], 95)).toBe(7);
  });
});

describe('summarize', () => {
  it('computes the summary and sorts without mutating input', () => {
    const input = [5, 1, 4, 2, 3];
    const s = summarize(input);
    expect(input).toEqual([5, 1, 4, 2, 3]);
    expect(s.count).toBe(5);
    expect(s.min).toBe(1);
    expect(s.max).toBe(5);
    expect(s.median).toBe(3);
    expect(s.mean).toBe(3);
    expect(s.p95).toBeCloseTo(4.8, 6);
  });

  it('ignores non-finite values', () => {
    const s = summarize([1, Number.NaN, 3, Number.POSITIVE_INFINITY]);
    expect(s.count).toBe(2);
    expect(s.median).toBe(2);
  });

  it('returns null stats when there are no values', () => {
    const s = summarize([]);
    expect(s).toEqual({ count: 0, min: null, median: null, p95: null, max: null, mean: null });
  });
});

describe('RateCounter', () => {
  it('counts events per second inside the window', () => {
    const rc = new RateCounter(1000);
    for (let i = 0; i < 5; i++) rc.add(1000 + i * 10);
    // 5 events over a 40 ms span -> 125/s.
    expect(rc.rate(1040)).toBeCloseTo(125, 6);
  });

  it('drops events older than the window', () => {
    const rc = new RateCounter(1000);
    rc.add(0);
    rc.add(500);
    rc.add(2000);
    // At t=2000 only the event at 2000 remains in the window, so the span is
    // zero and the rate is reported as 0.
    expect(rc.rate(2000)).toBe(0);
    // One more event 100 ms later -> 2 events over a 100 ms span.
    rc.add(2100);
    expect(rc.rate(2100)).toBeCloseTo(20, 6);
  });

  it('resets', () => {
    const rc = new RateCounter(1000);
    rc.add(10);
    rc.reset();
    expect(rc.rate(20)).toBe(0);
  });
});

describe('helpers', () => {
  it('round handles null and non-finite', () => {
    expect(round(null)).toBeNull();
    expect(round(Number.NaN)).toBeNull();
    expect(round(1.23456, 2)).toBe(1.23);
  });

  it('mean returns null for empty', () => {
    expect(mean([])).toBeNull();
    expect(mean([2, 4])).toBe(3);
  });

  it('roundSummary rounds all fields', () => {
    const s = roundSummary({ count: 2, min: 1.23456, median: 2.34567, p95: 3.45678, max: 4.56789, mean: 5.6789 });
    expect(s).toEqual({ count: 2, min: 1.2346, median: 2.3457, p95: 3.4568, max: 4.5679, mean: 5.6789 });
  });
});
