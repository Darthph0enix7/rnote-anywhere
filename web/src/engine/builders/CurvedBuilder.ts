import type { Element, PathBuilder, BuilderResult } from './common';
import type { PenPath, Segment } from '@/types/rnote';

function catmullRomToBezier(
  p0: [number, number], p1: [number, number],
  p2: [number, number], p3: [number, number],
): { cp1: [number, number]; cp2: [number, number]; end: [number, number] } {
  const cp1x = p1[0] + (p2[0] - p0[0]) / 6;
  const cp1y = p1[1] + (p2[1] - p0[1]) / 6;
  const cp2x = p2[0] - (p3[0] - p1[0]) / 6;
  const cp2y = p2[1] - (p3[1] - p1[1]) / 6;
  return { cp1: [cp1x, cp1y], cp2: [cp2x, cp2y], end: p2 };
}

export class CurvedBuilder implements PathBuilder {
  private buffer: Element[] = [];
  private consumed = 0;
  private first: Element | null = null;

  start(element: Element): void {
    this.first = element;
    this.buffer = [element];
    this.consumed = 0;
  }

  addElement(element: Element, isUp: boolean): BuilderResult {
    this.buffer.push(element);
    const n = this.buffer.length;

    if (n === 2) {
      this.consumed = 1;
      return { segments: [{ lineto: { end: this.buffer[1] } }], finished: isUp };
    }

    const segs: Segment[] = [];
    while (this.consumed + 3 < n) {
      const i = this.consumed;
      const p0 = this.buffer[i - 1].pos;
      const p1 = this.buffer[i].pos;
      const p2 = this.buffer[i + 1].pos;
      const p3 = this.buffer[i + 2].pos;
      const bz = catmullRomToBezier(p0, p1, p2, p3);
      segs.push({
        cubbezto: { cp1: bz.cp1, cp2: bz.cp2, end: { pos: bz.end, pressure: this.buffer[i + 1].pressure } },
      });
      this.consumed++;
    }

    if (isUp && segs.length === 0 && n > 1) {
      for (let i = this.consumed; i < n; i++) {
        segs.push({ lineto: { end: this.buffer[i] } });
      }
      this.consumed = n;
    }

    return { segments: segs, finished: isUp };
  }

  cancel(): void {
    this.buffer = [];
    this.first = null;
    this.consumed = 0;
  }

  getPreviewPath(): PenPath | null {
    if (!this.first || this.buffer.length < 2) return null;
    const segs: Segment[] = [];
    for (let i = 1; i < this.buffer.length; i++) {
      segs.push({ lineto: { end: this.buffer[i] } });
    }
    return { start: this.first, segments: segs };
  }
}
