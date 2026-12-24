import { describe, expect, it } from 'vitest';
import {
  buildReport,
  COPY_SAMPLES_NOTE,
  recordingFileName,
  recordingToJson,
  reportFileName,
  reportHasResults,
  reportToCopyJson,
  reportToJson,
  REPORT_VERSION,
  TIMING_NOTE,
  type CapabilitySnapshot,
  type ProbeReadoutSnapshot,
  type ProbeSettingsSnapshot,
} from './report';
import { RECORDING_UNITS, RECORDING_VERSION, RecorderCanvas, type RecordingStroke } from './recorder';

const readout: ProbeReadoutSnapshot = {
  pointerType: 'pen',
  pressure: 0.512345,
  tiltX: 12.3456,
  tiltY: -3.2,
  altitudeAngle: 1.23456,
  azimuthAngle: 0.12345,
  twist: 45.678,
  button: 0,
  buttons: 1,
  hoverSeen: true,
  eraserEndSeen: false,
  contextmenuEvents: 2,
  eventsPerSecond: 123.456,
  coalescedSamplesPerEvent: 1.75,
  pointercancelCount: 0,
  pointerEventCount: 50,
};

const capabilities: CapabilitySnapshot = {
  isSecureContext: true,
  canvasDesynchronizedRequested: true,
  canvasDesynchronizedReported: true,
  pointerrawupdate: true,
  coalescedEvents: true,
  predictedEvents: true,
  navigatorInk: true,
  offscreenCanvas2DInWorker: true,
  privateFileStorage: true,
  privateFileStorageNote: 'wrote and read back 12 bytes',
  filePickers: true,
  devicePixelRatio: 2,
  screenSize: { width: 800, height: 1280 },
  measuredRefreshRateHz: 60.1,
  hardwareConcurrency: 8,
  deviceMemory: 4,
  userAgent: 'test-agent',
};

const settings: ProbeSettingsSnapshot = {
  desynchronized: true,
  rawUpdate: true,
  coalesced: true,
  predicted: true,
  pointerSource: 'pointerrawupdate',
};

function sample(x: number, y: number, kind: RecordingStroke['samples'][number]['kind'] = 'move') {
  return {
    t: 10,
    x,
    y,
    pressure: 0.5,
    tiltX: 10,
    tiltY: -5,
    buttons: 1,
    pointerType: 'pen',
    kind,
    strokeEnded: kind === 'cancel',
  };
}

function stroke(overrides: Partial<RecordingStroke> = {}): RecordingStroke {
  return {
    startedAt: '2026-12-24T15:00:00.000Z',
    surface: 'probe-canvas',
    canvas: { cssWidth: 640, cssHeight: 480 },
    devicePixelRatio: 2,
    pointerType: 'pen',
    end: 'up',
    samples: [sample(10, 10, 'down'), sample(20, 20), sample(30, 30, 'up')],
    ...overrides,
  };
}

const timing = {
  handlerDelayMs: [1, 2, 3],
  drawDelayMs: [2, 4, 6],
  handlerWorkMs: [1, 2, 3],
  eventHandlerDelayMs: [1, 2],
  eventDrawDelayMs: [3, 4],
  eventHandlerWorkMs: [0.5, 0.6],
};

describe('buildReport', () => {
  const input = {
    generatedAt: '2026-12-24T15:00:00.000Z',
    url: 'http://serverlocal:8231/probe.html',
    readout,
    buttonLog: [
      {
        timeStamp: 1,
        type: 'pointerdown',
        pointerType: 'pen',
        button: 2,
        buttons: 2,
        buttonNames: ['barrel'],
        x: 10,
        y: 20,
        pressure: 0.5,
      },
    ],
    timing,
    benchmark: null,
    capabilities,
    recorder: { strokes: [stroke()], hoverSamples: [sample(5, 5, 'hover')] },
    settings,
  };

  it('builds a complete report with rounded readout', () => {
    const r = buildReport(input);
    expect(r.reportVersion).toBe(REPORT_VERSION);
    expect(r.reportVersion).toBe(2);
    expect(r.generatedAt).toBe('2026-12-24T15:00:00.000Z');
    expect(r.readout.pressure).toBe(0.5123);
    expect(r.readout.eventsPerSecond).toBe(123.5);
    expect(r.timing.handlerDelayMs.count).toBe(3);
    expect(r.timing.handlerDelayMs.median).toBe(2);
    expect(r.timing.drawDelayMs.p95).toBeCloseTo(5.8, 6);
    expect(r.timing.note).toContain(TIMING_NOTE);
    expect(r.buttonLog).toHaveLength(1);
    expect(r.capabilities.pointerrawupdate).toBe(true);
    expect(r.recorder.strokeCount).toBe(1);
    expect(r.recorder.sampleCount).toBe(3);
    expect(r.recorder.hoverSampleCount).toBe(1);
  });

  it('includes the full recording with a version number and units (fault 1)', () => {
    const r = buildReport(input);
    expect(r.recorder.version).toBe(RECORDING_VERSION);
    expect(r.recorder.units).toEqual(RECORDING_UNITS);
    expect(r.recorder.units.position.toLowerCase()).toContain('css pixel');
    expect(r.recorder.strokes).toHaveLength(1);
    expect(r.recorder.strokes[0]!.samples).toHaveLength(3);
    expect(r.recorder.strokes[0]!.samples[1]).toMatchObject({ x: 20, y: 20, kind: 'move' });
    // The downloaded report JSON carries the samples, not just counts.
    const parsed = JSON.parse(reportToJson(r)) as typeof r;
    expect(parsed.recorder.strokes[0]!.samples).toHaveLength(3);
    expect(parsed.recorder.strokes[0]!.canvas).toEqual({ cssWidth: 640, cssHeight: 480 });
    expect(parsed.recorder.strokes[0]!.devicePixelRatio).toBe(2);
  });

  it('copy JSON leaves the samples out and says so (fault 1)', () => {
    const r = buildReport(input);
    const parsed = JSON.parse(reportToCopyJson(r)) as Record<string, unknown>;
    const rec = parsed.recorder as Record<string, unknown>;
    expect(rec.strokes).toEqual([]);
    expect(rec.hoverSamples).toEqual([]);
    expect(rec.sampleCount).toBe(3);
    expect(rec.samplesOmitted).toBe(true);
    expect(rec.samplesNote).toBe(COPY_SAMPLES_NOTE);
  });

  it('recording download JSON carries every sample and the units', () => {
    const r = buildReport(input);
    const parsed = JSON.parse(recordingToJson(r, settings)) as Record<string, unknown>;
    expect(parsed.recordingVersion).toBe(RECORDING_VERSION);
    expect(parsed.units).toEqual(RECORDING_UNITS);
    expect(parsed.settings).toEqual(settings);
    expect(parsed.strokes).toHaveLength(1);
    expect((parsed.strokes as RecordingStroke[])[0]!.samples).toHaveLength(3);
    expect(parsed.sampleCount).toBe(3);
  });

  it('stores the switches with the result and summarises per-event timing (fault 6)', () => {
    const r = buildReport(input);
    expect(r.resultSets).toHaveLength(1);
    expect(r.resultSets[0]!.settings.pointerSource).toBe('pointerrawupdate');
    expect(r.resultSets[0]!.settings).toEqual(settings);
    expect(r.timing.eventHandlerDelayMs.count).toBe(2);
    expect(r.timing.eventDrawDelayMs.count).toBe(2);
    expect(r.timing.eventHandlerWorkMs.count).toBe(2);
    expect(r.timing.eventHandlerDelayMs.median).toBe(1.5);
    expect(r.currentResultSet).toBe(1);
  });

  it('lists every result set when a switch changed mid-session (fault 6)', () => {
    const setA = {
      id: 1,
      startedAt: '2026-12-24T15:00:00.000Z',
      endedAt: '2026-12-24T15:00:05.000Z',
      settings,
      timing: {
        handlerDelayMs: { count: 1, min: 1, median: 1, p95: 1, max: 1, mean: 1 },
        drawDelayMs: { count: 1, min: 1, median: 1, p95: 1, max: 1, mean: 1 },
        handlerWorkMs: { count: 1, min: 1, median: 1, p95: 1, max: 1, mean: 1 },
        eventHandlerDelayMs: { count: 1, min: 1, median: 1, p95: 1, max: 1, mean: 1 },
        eventDrawDelayMs: { count: 1, min: 1, median: 1, p95: 1, max: 1, mean: 1 },
        eventHandlerWorkMs: { count: 1, min: 1, median: 1, p95: 1, max: 1, mean: 1 },
      },
      benchmark: null,
      pointerEventCount: 1,
    };
    const setB = {
      ...setA,
      id: 2,
      endedAt: null,
      settings: { ...settings, rawUpdate: false, pointerSource: 'pointermove' as const },
    };
    const r = buildReport({ ...input, resultSets: [setA, setB] });
    expect(r.resultSets).toHaveLength(2);
    expect(r.resultSets[0]!.settings.pointerSource).toBe('pointerrawupdate');
    expect(r.resultSets[1]!.settings.pointerSource).toBe('pointermove');
    expect(r.resultSets[1]!.settings.rawUpdate).toBe(false);
    expect(r.currentResultSet).toBe(2);
  });

  it('does not share references with the input log or recording', () => {
    const r = buildReport(input);
    r.buttonLog[0]!.button = 99;
    expect(input.buttonLog[0]!.button).toBe(2);
    r.recorder.strokes[0]!.samples[0]!.x = 999;
    expect(input.recorder.strokes[0]!.samples[0]!.x).toBe(10);
  });

  it('serialises to JSON', () => {
    const r = buildReport(input);
    const parsed = JSON.parse(reportToJson(r)) as typeof r;
    expect(parsed.reportVersion).toBe(REPORT_VERSION);
    expect(parsed.readout.pointerType).toBe('pen');
    expect(parsed.recorder.strokes).toHaveLength(1);
  });

  it('is recognised as carrying results', () => {
    expect(reportHasResults(buildReport(input))).toBe(true);
    expect(reportHasResults(null)).toBe(false);
    expect(reportHasResults(undefined)).toBe(false);
  });

  it('handles an empty report (no samples)', () => {
    const r = buildReport({
      ...input,
      readout: { ...readout, pressure: null, tiltX: null },
      timing: {
        handlerDelayMs: [],
        drawDelayMs: [],
        handlerWorkMs: [],
        eventHandlerDelayMs: [],
        eventDrawDelayMs: [],
        eventHandlerWorkMs: [],
      },
      buttonLog: [],
      recorder: { strokes: [] },
    });
    expect(r.timing.handlerDelayMs).toEqual({ count: 0, min: null, median: null, p95: null, max: null, mean: null });
    expect(r.readout.pressure).toBeNull();
    expect(r.recorder.strokeCount).toBe(0);
  });
});

describe('recorder strokes in the report (fault 2)', () => {
  it('records CSS pixels relative to the canvas with size and dpr per stroke', () => {
    const rec = new RecorderCanvas('probe-canvas');
    const geometry = { left: 100, top: 50, cssWidth: 640, cssHeight: 480, devicePixelRatio: 2 };
    // clientX 173 -> 73 CSS px from the canvas left; DPR does not change it.
    rec.pointerDown(
      { pointerId: 1, pointerType: 'pen', timeStamp: 1, clientX: 100, clientY: 50, pressure: 0.5, tiltX: 0, tiltY: 0, buttons: 1 },
      geometry,
    );
    rec.pointerMove(
      { pointerType: 'pen', timeStamp: 2, clientX: 173, clientY: 70, pressure: 0.6, tiltX: 0, tiltY: 0, buttons: 1 },
      geometry,
      1,
    );
    const stroke = rec.pointerUp(
      { pointerId: 1, pointerType: 'pen', timeStamp: 3, clientX: 200, clientY: 90, pressure: 0, tiltX: 0, tiltY: 0, buttons: 0 },
      geometry,
    );
    expect(stroke).not.toBeNull();
    expect(stroke!.samples.map((s) => [s.x, s.y])).toEqual([
      [0, 0],
      [73, 20],
      [100, 40],
    ]);
    expect(stroke!.canvas).toEqual({ cssWidth: 640, cssHeight: 480 });
    expect(stroke!.devicePixelRatio).toBe(2);
    expect(stroke!.surface).toBe('probe-canvas');
    expect(stroke!.end).toBe('up');
  });

  it('the recorder canvas uses the same CSS-pixel coordinates as the main area', () => {
    const main = new RecorderCanvas('probe-canvas');
    const side = new RecorderCanvas('recorder-canvas');
    const geomMain = { left: 10, top: 20, cssWidth: 400, cssHeight: 300, devicePixelRatio: 1 };
    const geomSide = { left: 10, top: 500, cssWidth: 300, cssHeight: 200, devicePixelRatio: 2 };
    const ev = (clientX: number, clientY: number, t: number, buttons: number) => ({
      pointerType: 'pen',
      timeStamp: t,
      clientX,
      clientY,
      pressure: 0.5,
      tiltX: 0,
      tiltY: 0,
      buttons,
    });
    main.pointerDown({ ...ev(30, 40, 1, 1), pointerId: 1 }, geomMain);
    side.pointerDown({ ...ev(30, 540, 2, 1), pointerId: 2 }, geomSide);
    // Same offset from the canvas corner -> same recorded coordinates despite
    // different DPR and different canvas positions.
    expect(main.currentSamples[0]).toMatchObject({ x: 20, y: 20 });
    expect(side.currentSamples[0]).toMatchObject({ x: 20, y: 40 });
    expect(side.surface).toBe('recorder-canvas');
  });

  it('keeps hover samples but marks them, never merging them into a stroke', () => {
    const rec = new RecorderCanvas('probe-canvas');
    const geometry = { left: 0, top: 0, cssWidth: 400, cssHeight: 300, devicePixelRatio: 1 };
    const ev = (timeStamp: number, clientX: number, buttons: number) => ({
      pointerType: 'pen',
      timeStamp,
      clientX,
      clientY: 10,
      pressure: buttons ? 0.5 : 0,
      tiltX: 0,
      tiltY: 0,
      buttons,
    });
    // Hover before the stroke.
    rec.pointerMove(ev(1, 1, 0), geometry, null);
    // Stroke, with a hover move in the middle.
    rec.pointerDown({ ...ev(2, 10, 1), pointerId: 5 }, geometry);
    rec.pointerMove(ev(3, 20, 1), geometry, 5);
    rec.pointerMove(ev(4, 30, 0), geometry, 5);
    rec.pointerMove(ev(5, 40, 1), geometry, 5);
    rec.pointerUp({ ...ev(6, 50, 0), pointerId: 5 }, geometry);
    // Hover after the stroke.
    rec.pointerMove(ev(7, 60, 0), geometry, null);

    expect(rec.hoverSamples.length).toBe(3);
    expect(rec.hoverSamples.every((s) => s.kind === 'hover' && s.strokeEnded === false)).toBe(true);
    const stroke = rec.strokes[0]!;
    expect(stroke.samples.map((s) => s.kind)).toEqual(['down', 'move', 'move', 'up']);
    expect(stroke.samples.map((s) => s.t)).toEqual([2, 3, 5, 6]);
    // Hover sample at t=4 did not become part of the stroke.
    expect(stroke.samples.find((s) => s.t === 4)).toBeUndefined();
  });

  it('a pointercancel ends the stroke and is marked', () => {
    const rec = new RecorderCanvas('probe-canvas');
    const geometry = { left: 0, top: 0, cssWidth: 400, cssHeight: 300, devicePixelRatio: 1 };
    const ev = (timeStamp: number, clientX: number, buttons: number) => ({
      pointerType: 'pen',
      timeStamp,
      clientX,
      clientY: 10,
      pressure: buttons ? 0.5 : 0,
      tiltX: 0,
      tiltY: 0,
      buttons,
    });
    rec.pointerDown({ ...ev(1, 10, 1), pointerId: 9 }, geometry);
    rec.pointerMove(ev(2, 20, 1), geometry, 9);
    const cancelled = rec.pointerCancel({ ...ev(3, 20, 0), pointerId: 9 }, geometry);
    expect(cancelled).not.toBeNull();
    expect(cancelled!.end).toBe('cancel');
    const last = cancelled!.samples[cancelled!.samples.length - 1]!;
    expect(last.kind).toBe('cancel');
    expect(last.strokeEnded).toBe(true);
    // The stroke is finished: no longer active.
    expect(rec.activePointerId).toBeNull();
    expect(rec.strokes).toHaveLength(1);
    // A later pointerup for the same id is ignored (no second stroke).
    expect(rec.pointerUp({ ...ev(4, 20, 0), pointerId: 9 }, geometry)).toBeNull();
    expect(rec.strokes).toHaveLength(1);
  });
});

describe('reportFileName', () => {
  it('produces a safe json file name', () => {
    expect(reportFileName('2026-12-24T15:00:00.000Z')).toBe('probe-report-2026-12-24T15-00-00-000Z.json');
  });

  it('produces a safe recording file name', () => {
    expect(recordingFileName('2026-12-24T15:00:00.000Z')).toBe('probe-recording-2026-12-24T15-00-00-000Z.json');
  });
});
