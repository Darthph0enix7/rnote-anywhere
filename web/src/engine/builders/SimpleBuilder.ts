import type { Element, PathBuilder, BuilderResult } from './common';
import type { PenPath, Segment } from '@/types/rnote';

export class SimpleBuilder implements PathBuilder {
  private buffer: Element[] = [];
  private first: Element | null = null;

  start(element: Element): void {
    this.first = element;
    this.buffer = [element];
  }

  addElement(element: Element, isUp: boolean): BuilderResult {
    this.buffer.push(element);
    const segs = this.drainToSegments();
    return { segments: segs, finished: isUp };
  }

  cancel(): void {
    this.buffer = [];
    this.first = null;
  }

  getPreviewPath(): PenPath | null {
    if (!this.first || this.buffer.length < 2) return null;
    const segs: Segment[] = [];
    for (let i = 1; i < this.buffer.length; i++) {
      segs.push({ lineto: { end: this.buffer[i] } });
    }
    return { start: this.first, segments: segs };
  }

  private drainToSegments(): Segment[] {
    const segs: Segment[] = [];
    for (let i = 1; i < this.buffer.length; i++) {
      segs.push({ lineto: { end: this.buffer[i] } });
    }
    const last = this.buffer[this.buffer.length - 1];
    this.buffer = last ? [last] : [];
    return segs;
  }
}
