// Pure statistics helpers for the probe page. No DOM access.

export interface Percentiles {
  count: number;
  min: number | null;
  median: number | null;
  p95: number | null;
  max: number | null;
  mean: number | null;
}

/** Linear-interpolated percentile (same definition as Excel/numpy default). */
export function percentile(sorted: readonly number[], p: number): number | null {
  if (sorted.length === 0) return null;
  if (p <= 0) return sorted[0] ?? null;
  if (p >= 100) return sorted[sorted.length - 1] ?? null;
  const rank = (p / 100) * (sorted.length - 1);
  const lo = Math.floor(rank);
  const hi = Math.ceil(rank);
  const a = sorted[lo] ?? 0;
  const b = sorted[hi] ?? 0;
  return a + (b - a) * (rank - lo);
}

/** Summarise a list of values (does not mutate the input). Null-safe. */
export function summarize(values: readonly number[]): Percentiles {
  const clean = values.filter((v) => Number.isFinite(v)).sort((a, b) => a - b);
  if (clean.length === 0) {
    return { count: 0, min: null, median: null, p95: null, max: null, mean: null };
  }
  const sum = clean.reduce((acc, v) => acc + v, 0);
  return {
    count: clean.length,
    min: clean[0] ?? null,
    median: percentile(clean, 50),
    p95: percentile(clean, 95),
    max: clean[clean.length - 1] ?? null,
    mean: sum / clean.length,
  };
}

/** Running rate counter: returns events per second over a sliding window. */
export class RateCounter {
  private times: number[] = [];
  private readonly windowMs: number;

  constructor(windowMs = 1000) {
    this.windowMs = windowMs;
  }

  /** Record an event at `now` (ms, default `performance.now()`). Returns the current rate. */
  add(now: number = performance.now()): number {
    this.times.push(now);
    return this.rate(now);
  }

  /**
   * Current events per second without recording anything. The rate is the
   * count in the window divided by the span from the oldest remaining event to
   * `now`; with fewer than two distinct timestamps the span is zero and the
   * rate is 0 (a rate needs elapsed time).
   */
  rate(now: number = performance.now()): number {
    this.prune(now);
    const span = this.spanMs(now);
    if (this.times.length === 0 || span <= 0) return 0;
    return (this.times.length * 1000) / span;
  }

  reset(): void {
    this.times = [];
  }

  private prune(now: number): void {
    const cutoff = now - this.windowMs;
    let drop = 0;
    while (drop < this.times.length && (this.times[drop] ?? -Infinity) < cutoff) drop++;
    if (drop > 0) this.times.splice(0, drop);
  }

  private spanMs(now: number): number {
    const first = this.times[0];
    if (first === undefined) return 0;
    const last = this.times[this.times.length - 1] ?? first;
    return Math.max(now, last) - first;
  }
}

/** Mean of a list, or null when empty. */
export function mean(values: readonly number[]): number | null {
  const clean = values.filter((v) => Number.isFinite(v));
  if (clean.length === 0) return null;
  return clean.reduce((a, b) => a + b, 0) / clean.length;
}

/** Round to `digits` decimals, keeping null as null. */
export function round(v: number | null | undefined, digits = 3): number | null {
  if (v === null || v === undefined || !Number.isFinite(v)) return null;
  const f = 10 ** digits;
  return Math.round(v * f) / f;
}

/** Attach rounded copies to a summary for JSON output. */
export function roundSummary(s: Percentiles): Percentiles {
  return {
    count: s.count,
    min: round(s.min, 4),
    median: round(s.median, 4),
    p95: round(s.p95, 4),
    max: round(s.max, 4),
    mean: round(s.mean, 4),
  };
}
