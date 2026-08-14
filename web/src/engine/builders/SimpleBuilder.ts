import type { Element, PathBuilder, BuilderResult } from './common';
import type { Segment } from '@/types/rnote';

export class SimpleBuilder implements PathBuilder {
  private buffer: Element[] = [];

  start(element: Element): void {
    this.buffer = [element];
  }

  addElement(element: Element, isUp: boolean): BuilderResult {
    this.buffer.push(element);
    const segs = this.drainToSegments();
    return { segments: segs, finished: isUp };
  }

  cancel(): void {
    this.buffer = [];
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
