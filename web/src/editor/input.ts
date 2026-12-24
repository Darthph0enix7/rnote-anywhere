// Pen, touch, mouse and wheel input.
//
// The pen always draws. Fingers move the page: one pans, two pan and zoom. With touch drawing on,
// one finger draws until a second one turns it into a gesture.

export interface InputTarget {
  penDown(erase: boolean, sample: Float64Array): boolean;
  penMove(samples: Float64Array): void;
  penUp(sample: Float64Array): void;
  penDiscard(): void;
  panBy(dx: number, dy: number): void;
  zoomBy(factor: number, x: number, y: number): void;
}

export interface InputOptions {
  eraser: boolean;
  touchDrawing: boolean;
  /** Chrome on Android reports the side button as the tip while hovering. Elsewhere it is noise. */
  hoverTipIsButton: boolean;
}

/** A stroke this short before the pan button was pressed is an accident, not ink. */
const ACCIDENT_MS = 150;
/**
 * Tablets sometimes report a lifted pen in the middle of a stroke. The stroke only ends if nothing
 * else arrives for this long. A real end is reported by pointerup and is not delayed.
 */
const LIFT_MS = 100;
const LOG_SIZE = 600;
/** Fingers are ignored for this long after the pen, because the hand is still resting there. */
const PALM_MS = 400;
const WHEEL_LINE_PX = 40;
/** Bits of PointerEvent.buttons. */
const TIP_BUTTON = 1;
const BARREL_BUTTON = 2;
const MIDDLE_BUTTON = 4;
const ERASER_BUTTON = 32;

interface Point {
  x: number;
  y: number;
}

type Sample = [x: number, y: number, pressure: number, time: number];

export class PointerInput {
  readonly options: InputOptions = {
    eraser: false,
    touchDrawing: false,
    hoverTipIsButton: /Android|Harmony/i.test(globalThis.navigator?.userAgent ?? ''),
  };
  private drawing: {
    /** Usually one. A tablet can report the touch as a mouse and the movement as a pen. */
    ids: number[];
    erase: boolean;
    type: string;
    raw: boolean;
    start: number;
    /** The latest sample, to end the stroke with if the browser never reports the end. */
    last: Sample;
  } | null = null;
  private panning: { id: number; last: Point } | null = null;
  private readonly fingers = new Map<number, Point>();
  private lastPen = -Infinity;
  private hoverErase = false;
  private liftTimer: ReturnType<typeof setTimeout> | undefined;
  /** This pointer may start a stroke with a movement, because its pointerdown was used up. */
  private mayStart: { id: number; erase: boolean } | null = null;
  private readonly log: string[] = [];
  /** After panning with the tip on the surface, nothing is drawn until this pointer is lifted. */
  private waitForLift: number | null = null;
  private readonly abort = new AbortController();
  private readonly beforeInput = new Set<(e: PointerEvent) => void>();

  constructor(
    private readonly element: HTMLElement,
    private readonly target: InputTarget,
  ) {
    element.style.touchAction = 'none';
    const on = <K extends keyof HTMLElementEventMap>(
      type: K,
      handler: (e: HTMLElementEventMap[K]) => void,
    ) => element.addEventListener(type, handler, { passive: false, signal: this.abort.signal });

    // Registered before the handlers below, so that the log shows cause and effect in order
    for (const type of ['pointerdown', 'pointermove', 'pointerup', 'pointercancel', 'lostpointercapture'] as const) {
      element.addEventListener(type, (e) => this.noteEvent(e), { capture: true, signal: this.abort.signal });
    }
    on('pointerdown', (e) => this.down(e));
    on('pointerup', (e) => this.up(e, false));
    on('pointercancel', (e) => this.up(e, true));
    on('lostpointercapture', (e) => this.lost(e));
    on('contextmenu', (e) => e.preventDefault());
    on('wheel', (e) => this.wheel(e));
    // Exactly one source for the samples of a stroke. Raw updates arrive before the matching
    // pointermove, but only over HTTPS. Use them once one was really received, not when the
    // browser merely claims to support them.
    element.addEventListener(
      'pointerrawupdate',
      (event) => {
        const e = event as PointerEvent;
        // Button changes are left to the pointermove that follows
        if (!this.drawing?.ids.includes(e.pointerId)) return;
        if (!this.touches(e) || (e.buttons & MIDDLE_BUTTON) !== 0) return;
        this.drawing.raw = true;
        this.draw(e);
      },
      { signal: this.abort.signal },
    );
    on('pointermove', (e) => {
      if (e.pointerType !== 'touch') this.penOrMouseMove(e);
      else if (this.drawing?.ids.includes(e.pointerId)) {
        if (!this.drawing.raw) this.draw(e);
      } else this.move(e);
    });
  }

  /** The latest events and what was made of them, for finding problems with a tablet. */
  get logText(): string {
    return ['time type pointer id button buttons pressure x y', ...this.log].join('\n');
  }

  private note(text: string): void {
    this.log.push(text);
    if (this.log.length > LOG_SIZE) this.log.shift();
  }

  private noteEvent(e: PointerEvent): void {
    const n = (v: number, digits: number) => v.toFixed(digits);
    this.note(
      `${n(e.timeStamp, 1)} ${e.type} ${e.pointerType} ${e.pointerId} ${e.button} ${e.buttons} ${n(e.pressure, 3)} ${n(e.clientX, 1)} ${n(e.clientY, 1)}`,
    );
  }

  dispose(): void {
    this.notLifted();
    this.abort.abort();
  }

  /** Listeners told before a pointer is handled, for the interface to close menus and panels. */
  onPointerDown(listener: (e: PointerEvent) => void): () => void {
    this.beforeInput.add(listener);
    return () => this.beforeInput.delete(listener);
  }

  /** Ends all gestures and drops an unfinished stroke. */
  reset(): void {
    if (this.drawing) this.target.penDiscard();
    this.notLifted();
    this.drawing = null;
    this.mayStart = null;
    this.panning = null;
    this.fingers.clear();
    this.hoverErase = false;
    this.waitForLift = null;
  }

  private point(e: MouseEvent): Point {
    const rect = this.element.getBoundingClientRect();
    return { x: e.clientX - rect.left, y: e.clientY - rect.top };
  }

  private sample(e: PointerEvent): Sample {
    const { x, y } = this.point(e);
    // Mice report the neutral 0.5 themselves. Some tablets count as a mouse, so use what they send.
    const measured = e.pointerType === 'pen' || (e.pointerType === 'mouse' && e.pressure > 0);
    const pressure = measured ? e.pressure : 0.5;
    return [x, y, pressure, e.timeStamp];
  }

  private down(e: PointerEvent): void {
    e.preventDefault();
    // The interface hears about it first, so it can close panels before the stroke starts.
    for (const listener of this.beforeInput) listener(e);
    this.capture(e.pointerId);
    if (e.pointerType === 'touch') return this.fingerDown(e);
    this.waitForLift = null;
    this.mayStart = null;
    // Pen buttons can be set to a middle click, so this is not only for mice
    if (e.button === 1 || (e.buttons & MIDDLE_BUTTON) !== 0) return this.startPan(e);
    if (!this.wantsInk(e)) {
      // The tip can touch while this button is held, which is only reported as a movement
      if (e.pointerType === 'pen') this.mayStart = { id: e.pointerId, erase: this.wantsErase(e) };
      return;
    }
    if (this.drawing?.type === 'pen' && e.pointerType === 'mouse') return;
    this.startInk(e, this.wantsErase(e));
  }

  /** Whether the tip touches, as opposed to a side button that is pressed while hovering. */
  private wantsInk(e: PointerEvent): boolean {
    if (e.pointerType === 'mouse') return e.button === 0 || (e.buttons & TIP_BUTTON) !== 0;
    return e.button === 0 || e.pressure > 0;
  }

  private wantsErase(e: PointerEvent): boolean {
    if (e.pointerType !== 'pen') return false;
    return (e.buttons & (BARREL_BUTTON | ERASER_BUTTON)) !== 0 || this.hoverErase;
  }

  private startInk(e: PointerEvent, erase: boolean): void {
    this.panning = null;
    // The pen wins against a finger. Any other unfinished stroke is one whose end got lost.
    if (this.drawing?.type === 'touch') {
      this.drawing = null;
      this.target.penDiscard();
    } else this.finish();
    this.fingers.clear();
    this.mayStart = null;
    this.startDrawing(e, this.options.eraser || erase);
  }

  private startPan(e: PointerEvent): void {
    if (this.drawing) {
      if (e.timeStamp - this.drawing.start < ACCIDENT_MS) {
        this.notLifted();
        this.drawing = null;
        this.target.penDiscard();
      } else this.finish();
    }
    this.panning = { id: e.pointerId, last: this.point(e) };
  }

  /** End the stroke where it was last seen. */
  private finish(): void {
    if (!this.drawing) return;
    const { last } = this.drawing;
    this.notLifted();
    this.drawing = null;
    this.note('-> end, not reported by the browser');
    this.target.penUp(new Float64Array(last));
  }

  /**
   * Whether the tip is on the surface. Only the first and last button of a pointer cause
   * pointerdown and pointerup. All other changes arrive as movements.
   */
  private touches(e: PointerEvent): boolean {
    if (e.pointerType === 'touch') return true;
    if ((e.buttons & TIP_BUTTON) !== 0) return true;
    if (e.pointerType !== 'pen') return false;
    return (e.buttons & ERASER_BUTTON) !== 0 || ((e.buttons & BARREL_BUTTON) !== 0 && e.pressure > 0);
  }

  /** The pen seems to be lifted. Wait before ending the stroke, because it may be a glitch. */
  private maybeLifted(): void {
    if (!this.drawing || this.liftTimer !== undefined) return;
    this.liftTimer = setTimeout(() => {
      this.liftTimer = undefined;
      if (!this.drawing) return;
      const { ids, erase } = this.drawing;
      this.finish();
      // If it did not lift after all, the next movement continues in the same way
      this.mayStart = { id: ids.at(-1)!, erase };
    }, LIFT_MS);
  }

  private notLifted(): void {
    clearTimeout(this.liftTimer);
    this.liftTimer = undefined;
  }

  private lost(e: PointerEvent): void {
    if (this.panning?.id === e.pointerId) this.panning = null;
    if (this.drawing?.ids.includes(e.pointerId)) this.maybeLifted();
  }

  private startDrawing(e: PointerEvent, erase: boolean): void {
    const sample = this.sample(e);
    const accepted = this.target.penDown(erase, new Float64Array(sample));
    this.notLifted();
    this.note(`-> ${erase ? 'erase' : 'ink'}${accepted ? '' : ', outside of the page'}`);
    this.drawing = accepted
      ? { ids: [e.pointerId], erase, type: e.pointerType, raw: false, start: e.timeStamp, last: sample }
      : null;
  }

  private draw(e: PointerEvent): void {
    if (!this.drawing) return;
    this.notLifted();
    const events = e.getCoalescedEvents?.() ?? [];
    const samples = (events.length > 0 ? events : [e]).map((s) => this.sample(s));
    for (const sample of samples) {
      // A touching pen always has some pressure, so zero means that it was not reported
      if (e.pointerType === 'pen' && sample[2] === 0) sample[2] = this.drawing.last[2];
      this.drawing.last = sample;
    }
    this.target.penMove(new Float64Array(samples.flat()));
  }

  private move(e: PointerEvent): void {
    const now = this.point(e);
    const old = this.fingers.get(e.pointerId);
    if (!old) return;
    const other = [...this.fingers].find(([id]) => id !== e.pointerId)?.[1];
    this.fingers.set(e.pointerId, now);
    if (!other) {
      this.target.panBy(old.x - now.x, old.y - now.y);
      return;
    }
    const centre = (p: Point) => ({ x: (p.x + other.x) / 2, y: (p.y + other.y) / 2 });
    const distance = (p: Point) => Math.max(1, Math.hypot(p.x - other.x, p.y - other.y));
    const [from, to] = [centre(old), centre(now)];
    this.target.panBy(from.x - to.x, from.y - to.y);
    this.target.zoomBy(distance(now) / distance(old), to.x, to.y);
  }

  /** A movement that is not part of a stroke, or one that starts or ends an action. */
  private penOrMouseMove(e: PointerEvent): void {
    const pen = e.pointerType === 'pen';
    if (pen) {
      this.lastPen = e.timeStamp;
      if (!this.drawing) {
        const side = BARREL_BUTTON | ERASER_BUTTON | (this.options.hoverTipIsButton ? TIP_BUTTON : 0);
        this.hoverErase = e.pressure === 0 && (e.buttons & side) !== 0;
      }
    }
    const middle = (e.buttons & MIDDLE_BUTTON) !== 0;
    if (middle && !this.panning) this.startPan(e);
    if (e.buttons === 0 && e.pointerId === this.waitForLift) this.waitForLift = null;

    if (this.panning) {
      // The button and the movement can belong to different pointers, so any movement counts
      const now = this.point(e);
      this.target.panBy(this.panning.last.x - now.x, this.panning.last.y - now.y);
      this.panning.last = now;
      if (e.pointerId === this.panning.id && !middle) {
        this.panning = null;
        if (e.buttons !== 0) this.waitForLift = e.pointerId;
      }
      return;
    }
    const touching = this.touches(e);
    if (this.drawing) {
      if (this.drawing.ids.includes(e.pointerId)) {
        if (!touching) this.maybeLifted();
        else if (!this.drawing.raw) this.draw(e);
      } else if (pen && touching && e.pressure > 0 && this.drawing.type === 'mouse') {
        this.drawing.ids.push(e.pointerId);
        this.drawing.type = 'pen';
        this.drawing.raw = false;
        this.draw(e);
      }
      return;
    }
    // Hovering has no pressure, even if the browser reports a button for it
    if (!touching || e.pressure === 0 || this.waitForLift === e.pointerId) return;
    if (this.mayStart?.id === e.pointerId) this.startInk(e, this.mayStart.erase);
  }

  private fingerDown(e: PointerEvent): void {
    const penActive = this.drawing?.type === 'pen';
    if (penActive || e.timeStamp - this.lastPen < PALM_MS || this.fingers.size >= 2) return;
    this.fingers.set(e.pointerId, this.point(e));
    if (!this.options.touchDrawing) return;
    if (this.fingers.size === 1) {
      this.startDrawing(e, this.options.eraser);
    } else if (this.drawing?.type === 'touch') {
      this.drawing = null;
      this.target.penDiscard();
    }
  }

  private up(e: PointerEvent, cancelled: boolean): void {
    if (e.pointerType === 'pen') {
      this.lastPen = e.timeStamp;
      this.hoverErase = false;
    }
    if (this.waitForLift === e.pointerId) this.waitForLift = null;
    if (this.mayStart?.id === e.pointerId) this.mayStart = null;
    if (this.panning?.id === e.pointerId) this.panning = null;
    this.fingers.delete(e.pointerId);
    if (!this.drawing?.ids.includes(e.pointerId)) return;
    this.notLifted();
    const { type, last } = this.drawing;
    this.drawing = null;
    // The browser took over a touch, so it was not meant as ink. A pen stroke is always kept.
    if (cancelled && type === 'touch') this.target.penDiscard();
    else {
      // Browsers report no pressure for a lifted pen, which would end every stroke in a spike
      const [x, y, , time] = this.sample(e);
      this.target.penUp(new Float64Array([x, y, last[2], time]));
    }
  }

  private wheel(e: WheelEvent): void {
    e.preventDefault();
    const unit = e.deltaMode === WheelEvent.DOM_DELTA_LINE ? WHEEL_LINE_PX : 1;
    // Trackpad pinches arrive as wheel events with ctrlKey set
    if (e.ctrlKey || e.metaKey) {
      const { x, y } = this.point(e);
      const step = Math.max(-50, Math.min(50, e.deltaY * unit));
      this.target.zoomBy(Math.exp(-step * 0.01), x, y);
    } else {
      this.target.panBy(e.deltaX * unit, e.deltaY * unit);
    }
  }

  private capture(id: number): void {
    try {
      this.element.setPointerCapture(id);
    } catch {
      // The pointer is already gone, or it is a synthetic one in a test
    }
  }
}
