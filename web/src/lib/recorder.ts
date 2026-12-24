// Probe recorder logic shared by the main drawing area and the recorder canvas.
// Pure logic: no DOM access. Every recorded sample is in CSS pixels relative
// to the top-left corner of the canvas it was recorded on, so samples from the
// two surfaces share one coordinate system. Each recorded stroke also carries
// the canvas size in CSS pixels and the devicePixelRatio at the time, so a
// replay can scale it correctly.

/** Bump when a field is added, removed or changes units. */
export const RECORDING_VERSION = 2;

/** Units of every coordinate and time field in a recording. */
export const RECORDING_UNITS: RecordingUnits = {
  position:
    'CSS pixels relative to the top-left corner of the canvas named in the stroke; independent of devicePixelRatio',
  pressure: 'unitless 0..1 as reported by PointerEvent.pressure',
  tiltX: 'degrees',
  tiltY: 'degrees',
  twist: 'degrees',
  time: 'milliseconds, PointerEvent.timeStamp (same time origin as performance.now())',
};

export interface RecordingUnits {
  position: string;
  pressure: string;
  tiltX: string;
  tiltY: string;
  twist: string;
  time: string;
}

/**
 * Which surface a recording was made on. The absolute samples do not depend on
 * it (both surfaces record CSS pixels relative to their own canvas), but it
 * tells a replay which canvas size applies.
 */
export type RecordingSurface = 'probe-canvas' | 'recorder-canvas';

export type SampleKind = 'down' | 'move' | 'up' | 'hover' | 'cancel';

/** One pointer sample. All coordinates are CSS px relative to the canvas. */
export interface RecordingSample {
  /** event.timeStamp in ms. */
  t: number;
  /** CSS px from the canvas left edge. */
  x: number;
  /** CSS px from the canvas top edge. */
  y: number;
  pressure: number;
  tiltX: number;
  tiltY: number;
  buttons: number;
  pointerType: string;
  /**
   * What the sample is. 'hover' samples (no button down) are kept but marked
   * so they are never merged into the neighbouring stroke; 'cancel' is the
   * pointercancel that ended the stroke and carries strokeEnded: true.
   */
  kind: SampleKind;
  /** True only on the 'cancel' sample that ended a stroke. */
  strokeEnded: boolean;
}

/** One continuous pointer stroke. */
export interface RecordingStroke {
  /** ISO time the stroke was started (pointerdown received). */
  startedAt: string;
  /** Surface the stroke was recorded on. */
  surface: RecordingSurface;
  /** Canvas logical size in CSS px when the stroke was recorded. */
  canvas: { cssWidth: number; cssHeight: number };
  /** window.devicePixelRatio when the stroke was recorded. */
  devicePixelRatio: number;
  /** pointerType of the stroke. */
  pointerType: string;
  /** How the stroke ended: 'up', 'cancel', or 'open' when still unfinished. */
  end: 'up' | 'cancel' | 'open';
  samples: RecordingSample[];
}

/** The fields of a PointerEvent the recorder reads. */
export interface PointerSampleLike {
  timeStamp: number;
  clientX: number;
  clientY: number;
  pressure: number;
  tiltX: number;
  tiltY: number;
  buttons: number;
  pointerType: string;
}

/** Pointer event with the id needed to tell the drawing pointer from others. */
export interface RecorderPointerEvent extends PointerSampleLike {
  pointerId: number;
}

/** Canvas geometry captured in CSS pixels. */
export interface CanvasGeometry {
  /** Bounding rect's client left. */
  left: number;
  /** Bounding rect's client top. */
  top: number;
  /** Bounding rect width in CSS px. */
  cssWidth: number;
  /** Bounding rect height in CSS px. */
  cssHeight: number;
  /** window.devicePixelRatio at the time. */
  devicePixelRatio: number;
}

function round2(v: number): number {
  return Number.isFinite(v) ? Math.round(v * 100) / 100 : 0;
}

function round4(v: number): number {
  return Number.isFinite(v) ? Math.round(v * 10000) / 10000 : 0;
}

/**
 * Convert a pointer sample to a recording sample. `left`/`top` are the canvas
 * bounding rect's client coordinates; the result is CSS px relative to the
 * canvas, independent of devicePixelRatio and of the backing-store size.
 */
export function toRecordingSample(
  e: PointerSampleLike,
  left: number,
  top: number,
  kind: SampleKind,
): RecordingSample {
  return {
    t: round2(e.timeStamp),
    x: round2(e.clientX - left),
    y: round2(e.clientY - top),
    pressure: round4(e.pressure),
    tiltX: round2(e.tiltX),
    tiltY: round2(e.tiltY),
    buttons: e.buttons,
    pointerType: e.pointerType,
    kind,
    strokeEnded: kind === 'cancel',
  };
}

/**
 * A recorder stroke under construction. The `probe` (main drawing area) and
 * `recorder` (separate recorder canvas) each have one; the surface name is
 * stored on the stroke.
 */
export class RecorderCanvas {
  private currentStroke: RecordingStroke | null = null;
  private currentId: number | null = null;
  /** Finished strokes, in recording order. */
  readonly strokes: RecordingStroke[] = [];
  /**
   * Hover samples collected between strokes: kept, marked kind: 'hover', and
   * never concatenated into a stroke, so a replay never merges them with the
   * stroke that follows.
   */
  readonly hoverSamples: RecordingSample[] = [];

  constructor(
    readonly surface: RecordingSurface,
    private readonly maxHoverSamples = 4000,
  ) {}

  /** Active pointer id of the stroke being recorded, if any. */
  get activePointerId(): number | null {
    return this.currentId;
  }

  /** Samples of the stroke being recorded (empty when idle). */
  get currentSamples(): readonly RecordingSample[] {
    return this.currentStroke?.samples ?? [];
  }

  /**
   * Begin a stroke (pointerdown). Returns true when a new stroke was opened.
   */
  pointerDown(e: RecorderPointerEvent, geometry: CanvasGeometry): boolean {
    // A second pointer while one is drawing is ignored; hover-style pointers
    // in the recorder canvas are recorded as hover samples by pointerMove.
    if (this.currentStroke !== null) {
      this.recordHover(toRecordingSample(e, geometry.left, geometry.top, 'hover'));
      return false;
    }
    this.currentId = e.pointerId;
    this.currentStroke = {
      startedAt: new Date().toISOString(),
      surface: this.surface,
      canvas: { cssWidth: round2(geometry.cssWidth), cssHeight: round2(geometry.cssHeight) },
      devicePixelRatio: geometry.devicePixelRatio,
      pointerType: e.pointerType || 'unknown',
      end: 'open',
      samples: [toRecordingSample(e, geometry.left, geometry.top, 'down')],
    };
    return true;
  }

  /** True when this pointer id is the stroke currently being recorded. */
  isActive(pointerId: number): boolean {
    return this.currentId === pointerId;
  }

  /**
   * Record one pointermove or coalesced sample.
   *
   * - A sample with no button down is a hover sample: it is stored in
   *   `hoverSamples` marked kind: 'hover' and never enters a stroke.
   * - A sample with a button down while a stroke is active is part of the
   *   stroke (kind: 'move').
   * - A sample with a button down when no stroke is active (a pointerdown was
   *   missed) is ignored, because a stroke always starts with a pointerdown.
   */
  pointerMove(
    e: PointerSampleLike,
    geometry: { left: number; top: number },
    pointerId: number | null,
  ): void {
    const sample = toRecordingSample(e, geometry.left, geometry.top, e.buttons === 0 ? 'hover' : 'move');
    if (sample.kind === 'hover' || this.currentStroke === null) {
      // Hover when idle, or the non-drawing pointer while drawing, or hover
      // moves during a stroke: all go to hoverSamples, never into the stroke.
      if (sample.kind === 'hover' || this.currentId === null) this.recordHover(sample);
      return;
    }
    if (pointerId !== null && pointerId !== this.currentId) {
      return; // a different pointer is moving: not part of the stroke
    }
    this.currentStroke.samples.push(sample);
  }

  /** Record pointerup: ends the stroke with end: 'up'. Returns the stroke or null. */
  pointerUp(e: RecorderPointerEvent, geometry: { left: number; top: number }): RecordingStroke | null {
    if (!this.isActive(e.pointerId)) return null;
    if (this.currentStroke) {
      this.currentStroke.samples.push(toRecordingSample(e, geometry.left, geometry.top, 'up'));
      this.currentStroke.end = 'up';
    }
    return this.finishStroke();
  }

  /**
   * Record pointercancel: ends the stroke immediately with end: 'cancel', and
   * appends a marked 'cancel' sample (strokeEnded: true). Returns the stroke or
   * null when no stroke of this pointer was active.
   */
  pointerCancel(e: RecorderPointerEvent, geometry: { left: number; top: number }): RecordingStroke | null {
    if (!this.isActive(e.pointerId)) return null;
    if (this.currentStroke) {
      this.currentStroke.samples.push(toRecordingSample(e, geometry.left, geometry.top, 'cancel'));
      this.currentStroke.end = 'cancel';
    }
    return this.finishStroke();
  }

  /**
   * Flush a stroke that was never ended (for example when recording stops
   * mid-stroke): it is kept with end: 'open' so its samples are not lost.
   */
  finishOpen(): RecordingStroke | null {
    return this.finishStroke();
  }

  /** Push the current stroke into `strokes` and clear the in-progress state. */
  private finishStroke(): RecordingStroke | null {
    const stroke = this.currentStroke;
    this.currentStroke = null;
    this.currentId = null;
    if (!stroke || stroke.samples.length === 0) return null;
    this.strokes.push(stroke);
    return stroke;
  }

  private recordHover(sample: RecordingSample): void {
    this.hoverSamples.push({ ...sample, kind: 'hover', strokeEnded: false });
    while (this.hoverSamples.length > this.maxHoverSamples) this.hoverSamples.shift();
  }

  /** Clear the current stroke, every stored stroke and the hover samples. */
  clear(): void {
    this.currentStroke = null;
    this.currentId = null;
    this.strokes.length = 0;
    this.hoverSamples.length = 0;
  }
}

/** Sample count across finished strokes (not counting the in-progress one). */
export function countSamples(strokes: readonly RecordingStroke[]): number {
  return strokes.reduce((n, s) => n + s.samples.length, 0);
}
