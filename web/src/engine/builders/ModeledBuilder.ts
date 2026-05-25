import type { Element, PathBuilder, BuilderResult } from './common';
import { lerp } from './common';
import type { PenPath, Segment } from '@/types/rnote';

export class ModeledBuilder implements PathBuilder {
  private buffer: Element[] = [];
  private smoothed: Element[] = [];
  private prediction: Element[] = [];
  private lastTime = 0;
  private speeds: number[] = [];
  private first: Element | null = null;
  private readonly smoothingAlpha = 0.3;
  private readonly predictMax = 6;

  start(element: Element): void {
    this.first = element;
    this.buffer = [element];
    this.smoothed = [element];
    this.prediction = [];
    this.lastTime = performance.now();
    this.speeds = [];
  }

  addElement(element: Element, isUp: boolean): BuilderResult {
    const now = performance.now();
    const dt = Math.max(1, now - this.lastTime);
    this.lastTime = now;
    this.buffer.push(element);

    const prev = this.smoothed[this.smoothed.length - 1];
    const smoothed: Element = {
      pos: [
        lerp(prev.pos[0], element.pos[0], this.smoothingAlpha),
        lerp(prev.pos[1], element.pos[1], this.smoothingAlpha),
      ],
      pressure: lerp(prev.pressure, element.pressure, this.smoothingAlpha),
    };
    this.smoothed.push(smoothed);

    if (this.smoothed.length >= 2) {
      const prevS = this.smoothed[this.smoothed.length - 2];
      const dx = smoothed.pos[0] - prevS.pos[0];
      const dy = smoothed.pos[1] - prevS.pos[1];
      this.speeds.push(Math.sqrt(dx * dx + dy * dy) / dt);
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
    this.first = null;
  }

  getPreviewPath(): PenPath | null {
    if (!this.first) return null;
    const allPts = [...this.buffer, ...this.prediction];
    if (allPts.length < 2) return null;
    const segs: Segment[] = [];
    for (let i = 1; i < allPts.length; i++) {
      segs.push({ lineto: { end: allPts[i] } });
    }
    return { start: this.first, segments: segs };
  }

  private genPrediction(): void {
    if (this.speeds.length === 0) { this.prediction = []; return; }
    const recent = this.speeds.slice(-4);
    const avgSpeed = recent.reduce((a, b) => a + b, 0) / recent.length;
    if (avgSpeed < 0.1) { this.prediction = []; return; }

    const dir = this.getDirection();
    if (!dir) { this.prediction = []; return; }

    const last = this.smoothed[this.smoothed.length - 1];
    const stepSize = Math.min(40 / this.predictMax, avgSpeed * 8);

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
