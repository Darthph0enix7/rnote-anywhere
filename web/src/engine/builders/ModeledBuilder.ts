import type { Element, PathBuilder, BuilderResult } from './common';
import { lerp } from './common';
import type { Segment } from '@/types/rnote';

// Speed-adaptive EMA smoothing + velocity prediction, approximating Rust's
// PenPathModeledBuilder (ink-stroke-modeler):
//   - slow movements: high alpha (follows the cursor closely, low latency)
//   - fast movements: low alpha (damps jitter, fluid flicks)
//   - prediction: velocity-extrapolated points along the current movement
//     tangent, decayed over PREDICT_MAX steps. The live preview renders
//     buffer + prediction; on commit the prediction is dropped (Rust
//     draw_styled includes prediction_buffer, build_segments_end does not).
export class ModeledBuilder implements PathBuilder {
  private buffer: Element[] = [];
  private smoothed: Element[] = [];
  private prediction: Element[] = [];
  private lastTime = 0;
  private speeds: number[] = [];
  private readonly predictMax = 5;
  // EMA alpha bounds (slow -> fast)
  private readonly alphaSlow = 0.85;
  private readonly alphaFast = 0.25;
  private readonly speedSlow = 20; // px/s below which we follow closely
  private readonly speedFast = 300; // px/s above which we damp hard

  start(element: Element): void {
    this.buffer = [element];
    this.smoothed = [element];
    this.prediction = [];
    this.lastTime = performance.now();
    this.speeds = [];
  }

  addElement(element: Element, isUp: boolean): BuilderResult {
    const now = performance.now();
    // performance.now() is in ms — convert to seconds so speed is px/s.
    const dtMs = Math.max(1, now - this.lastTime);
    const dtSec = dtMs / 1000;
    this.lastTime = now;
    this.buffer.push(element);

    const prev = this.smoothed[this.smoothed.length - 1];

    const dx = element.pos[0] - prev.pos[0];
    const dy = element.pos[1] - prev.pos[1];
    const speed = Math.sqrt(dx * dx + dy * dy) / dtSec;

    // Speed-adaptive smoothing alpha (when lifting pen, snap precisely to release point)
    let alpha: number;
    if (isUp) {
      alpha = 1.0;
    } else if (speed <= this.speedSlow) {
      alpha = this.alphaSlow;
    } else if (speed >= this.speedFast) {
      alpha = this.alphaFast;
    } else {
      alpha = this.alphaSlow - ((speed - this.speedSlow) / (this.speedFast - this.speedSlow)) * (this.alphaSlow - this.alphaFast);
    }

    const smoothed: Element = {
      pos: [
        lerp(prev.pos[0], element.pos[0], alpha),
        lerp(prev.pos[1], element.pos[1], alpha),
      ],
      pressure: lerp(prev.pressure, element.pressure, alpha),
    };
    this.smoothed.push(smoothed);

    if (this.smoothed.length >= 2) {
      const prevS = this.smoothed[this.smoothed.length - 2];
      const sdx = smoothed.pos[0] - prevS.pos[0];
      const sdy = smoothed.pos[1] - prevS.pos[1];
      this.speeds.push(Math.sqrt(sdx * sdx + sdy * sdy) / dtSec);
    }

    if (!isUp) this.genPrediction(); else this.prediction = [];

    const segs: Segment[] = [];
    for (let i = 1; i < this.smoothed.length; i++) {
      segs.push({ lineto: { end: this.smoothed[i] } });
    }
    const lastSm = this.smoothed[this.smoothed.length - 1];
    this.smoothed = [lastSm];
    this.speeds = this.speeds.length > 0 ? [this.speeds[this.speeds.length - 1]] : [];

    return { segments: segs, finished: isUp };
  }

  cancel(): void {
    this.buffer = [];
    this.smoothed = [];
    this.prediction = [];
  }

  /** Predicted continuation elements (retained for interface compatibility). */
  getPrediction(): Element[] {
    return [];
  }

  private genPrediction(): void {
    if (this.speeds.length === 0) { this.prediction = []; return; }
    const recent = this.speeds.slice(-4);
    const avgSpeed = recent.reduce((a, b) => a + b, 0) / recent.length;
    // avgSpeed is now in px/s.
    if (avgSpeed < 10) { this.prediction = []; return; }

    const dir = this.getDirection();
    if (!dir) { this.prediction = []; return; }

    const last = this.smoothed[this.smoothed.length - 1];
    // Predict ahead proportional to speed (capped), decaying per step.
    // ~16ms per step in px, 5 steps ≈ 80ms of prediction ahead.
    const stepSize = Math.min(60 / this.predictMax, (avgSpeed / 1000) * 16);

    this.prediction = [];
    let px = last.pos[0], py = last.pos[1];
    for (let i = 0; i < this.predictMax; i++) {
      const f = 1 - i / this.predictMax;
      px += dir[0] * stepSize * f;
      py += dir[1] * stepSize * f;
      this.prediction.push({ pos: [px, py], pressure: last.pressure * 0.8 });
    }
  }

  private getDirection(): [number, number] | null {
    const n = this.smoothed.length;
    if (n < 2) return null;
    const a = this.smoothed[n - 2].pos;
    const b = this.smoothed[n - 1].pos;
    const dx = b[0] - a[0], dy = b[1] - a[1];
    const mag = Math.sqrt(dx * dx + dy * dy);
    if (mag < 0.01) return null;
    return [dx / mag, dy / mag];
  }
}
