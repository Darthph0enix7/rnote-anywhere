// Probe report builder. Pure logic: takes plain snapshots of the probe state
// and produces one JSON-serialisable report object. No DOM access.

import { round, roundSummary, summarize, type Percentiles } from './stats';
import {
  RECORDING_UNITS,
  RECORDING_VERSION,
  countSamples,
  type RecordingStroke,
  type RecordingUnits,
} from './recorder';

export const REPORT_VERSION = 2;

/** Live readout counters kept by the probe page. */
export interface ProbeReadoutSnapshot {
  pointerType: string | null;
  pressure: number | null;
  tiltX: number | null;
  tiltY: number | null;
  altitudeAngle: number | null;
  azimuthAngle: number | null;
  twist: number | null;
  button: number | null;
  buttons: number | null;
  hoverSeen: boolean;
  eraserEndSeen: boolean;
  contextmenuEvents: number;
  eventsPerSecond: number;
  coalescedSamplesPerEvent: number | null;
  pointercancelCount: number;
  pointerEventCount: number;
}

/** One row of the button / contextmenu log. */
export interface ButtonLogEntry {
  timeStamp: number;
  type: string;
  pointerType: string;
  button: number;
  buttons: number;
  buttonNames: string[];
  x: number;
  y: number;
  pressure: number;
}

export interface TimingSnapshot {
  /** event.timeStamp -> handler entry, ms. */
  handlerDelayMs: number[];
  /** event.timeStamp -> end of drawing, ms. */
  drawDelayMs: number[];
  /** Handler work only: handler entry -> end of drawing, ms. */
  handlerWorkMs: number[];
  /** Per-event timings (one entry per pointer event, not per coalesced sample). */
  eventHandlerDelayMs: number[];
  eventDrawDelayMs: number[];
  eventHandlerWorkMs: number[];
}

/** Switches that were active while a result set was recorded. */
export interface ProbeSettingsSnapshot {
  desynchronized: boolean;
  rawUpdate: boolean;
  coalesced: boolean;
  predicted: boolean;
  /** Which pointer event was listened to: 'pointerrawupdate' or 'pointermove'. */
  pointerSource: 'pointerrawupdate' | 'pointermove';
}

export interface TileBenchmarkResult {
  mainThread: {
    msPerTile: Percentiles;
    totalMs: number;
    tiles: number;
    strokesPerTile: number;
    samplesPerStroke: number;
  };
  worker: {
    msPerTile: Percentiles;
    totalMs: number;
    tiles: number;
    strokesPerTile: number;
    samplesPerStroke: number;
    available: boolean;
    note?: string;
  };
  onScreen30: {
    ms: number | null;
    method: string;
  };
  tileSize: number;
  seed: number;
}

export interface CapabilitySnapshot {
  isSecureContext: boolean | null;
  canvasDesynchronizedRequested: boolean;
  canvasDesynchronizedReported: boolean | null;
  pointerrawupdate: boolean | null;
  coalescedEvents: boolean | null;
  predictedEvents: boolean | null;
  navigatorInk: boolean | null;
  offscreenCanvas2DInWorker: boolean | null;
  privateFileStorage: boolean | null;
  privateFileStorageNote: string | null;
  filePickers: boolean | null;
  devicePixelRatio: number | null;
  screenSize: { width: number; height: number } | null;
  measuredRefreshRateHz: number | null;
  hardwareConcurrency: number | null;
  deviceMemory: number | null;
  userAgent: string | null;
}

/**
 * One result set: the numbers collected while one combination of switches was
 * active. Changing a switch starts a new set, so sets can be compared.
 */
export interface ProbeResultSet {
  /** Increments from 1 for every new switch combination in a session. */
  id: number;
  startedAt: string;
  endedAt: string | null;
  /** Switches active while this set was recorded. */
  settings: ProbeSettingsSnapshot;
  timing: {
    handlerDelayMs: Percentiles;
    drawDelayMs: Percentiles;
    handlerWorkMs: Percentiles;
    eventHandlerDelayMs: Percentiles;
    eventDrawDelayMs: Percentiles;
    eventHandlerWorkMs: Percentiles;
  };
  benchmark: TileBenchmarkResult | null;
  /** How many pointer events were processed while this set was active. */
  pointerEventCount: number;
}

/** The full recording section of the report. */
export interface RecordingReport {
  version: number;
  units: RecordingUnits;
  strokes: RecordingStroke[];
  /** Kept hover samples; marked 'hover' and never merged into a stroke. */
  hoverSamples: RecordingStroke['samples'];
  strokeCount: number;
  sampleCount: number;
  hoverSampleCount: number;
}

/** What the report fits into the clipboard-friendly JSON. */
export interface CopyReportInput {
  /** True when the samples were left out of the copied JSON. */
  samplesOmitted: boolean;
  /** Human explanation shown when samplesOmitted is true. */
  note: string;
}

export interface ProbeReport {
  reportVersion: number;
  generatedAt: string;
  url: string;
  readout: ProbeReadoutSnapshot;
  buttonLog: ButtonLogEntry[];
  timing: {
    handlerDelayMs: Percentiles;
    drawDelayMs: Percentiles;
    handlerWorkMs: Percentiles;
    eventHandlerDelayMs: Percentiles;
    eventDrawDelayMs: Percentiles;
    eventHandlerWorkMs: Percentiles;
    note: string;
  };
  benchmark: TileBenchmarkResult | null;
  capabilities: CapabilitySnapshot;
  recorder: RecordingReport;
  /** One entry per switch combination; the last one is the current one. */
  resultSets: ProbeResultSet[];
  /** Which result set the top-level `timing` and `benchmark` belong to. */
  currentResultSet: number | null;
}

export const TIMING_NOTE =
  'These times are measured inside the web page from event.timeStamp to the handler and ' +
  'to the end of drawing. They are NOT pen-to-screen latency, which a web page cannot ' +
  'measure. Film the tablet at 240 fps in slow motion to estimate real latency.';

export const EVENTS_TIMING_NOTE =
  'Per-event times are measured once per pointer event (not once per coalesced sample) and ' +
  'only while drawing; the sample arrays are per coalesced sample.';

export const COPY_SAMPLES_NOTE =
  'The copied JSON leaves out the recorded samples to stay small; use "Download recording" or ' +
  '"Download report" for the complete recording.';

function summarizeTimingBlock(timing: Partial<TimingSnapshot>): ProbeReport['timing'] {
  return {
    handlerDelayMs: roundSummary(summarize(timing.handlerDelayMs ?? [])),
    drawDelayMs: roundSummary(summarize(timing.drawDelayMs ?? [])),
    handlerWorkMs: roundSummary(summarize(timing.handlerWorkMs ?? [])),
    eventHandlerDelayMs: roundSummary(summarize(timing.eventHandlerDelayMs ?? [])),
    eventDrawDelayMs: roundSummary(summarize(timing.eventDrawDelayMs ?? [])),
    eventHandlerWorkMs: roundSummary(summarize(timing.eventHandlerWorkMs ?? [])),
    note: `${TIMING_NOTE} ${EVENTS_TIMING_NOTE}`,
  };
}

/** Deep-copy a benchmark result so the report never shares references. */
function copyBenchmark(b: TileBenchmarkResult | null): TileBenchmarkResult | null {
  if (!b) return null;
  return {
    mainThread: { ...b.mainThread, msPerTile: { ...b.mainThread.msPerTile } },
    worker: { ...b.worker, msPerTile: { ...b.worker.msPerTile } },
    onScreen30: { ...b.onScreen30 },
    tileSize: b.tileSize,
    seed: b.seed,
  };
}

/** Deep-copy a recording stroke so the report never shares references. */
function copyStroke(s: RecordingStroke): RecordingStroke {
  return {
    ...s,
    canvas: { ...s.canvas },
    samples: s.samples.map((p) => ({ ...p })),
  };
}

/** Assemble the recording section from strokes and hover samples. */
export function buildRecording(
  strokes: readonly RecordingStroke[],
  hoverSamples: readonly RecordingStroke['samples'][number][] = [],
): RecordingReport {
  const copiedStrokes = strokes.map(copyStroke);
  const copiedHover = hoverSamples.map((p) => ({ ...p, kind: 'hover' as const, strokeEnded: false }));
  return {
    version: RECORDING_VERSION,
    units: { ...RECORDING_UNITS },
    strokes: copiedStrokes,
    hoverSamples: copiedHover,
    strokeCount: copiedStrokes.length,
    sampleCount: countSamples(copiedStrokes),
    hoverSampleCount: copiedHover.length,
  };
}

/** Build the complete report object. Pure function of its inputs. */
export function buildReport(input: {
  generatedAt?: string;
  url: string;
  readout: ProbeReadoutSnapshot;
  buttonLog: readonly ButtonLogEntry[];
  timing: TimingSnapshot;
  benchmark: TileBenchmarkResult | null;
  capabilities: CapabilitySnapshot;
  recorder: { strokes: readonly RecordingStroke[]; hoverSamples?: readonly RecordingStroke['samples'][number][] };
  settings?: ProbeSettingsSnapshot;
  resultSets?: readonly ProbeResultSet[];
}): ProbeReport {
  const recording = buildRecording(input.recorder.strokes, input.recorder.hoverSamples ?? []);
  const settings: ProbeSettingsSnapshot = input.settings ?? {
    desynchronized: true,
    rawUpdate: true,
    coalesced: true,
    predicted: true,
    pointerSource: 'pointerrawupdate',
  };
  const timing = summarizeTimingBlock(input.timing);
  const benchmark = copyBenchmark(input.benchmark);
  let resultSets: ProbeResultSet[];
  if (input.resultSets && input.resultSets.length > 0) {
    resultSets = input.resultSets.map(copyResultSet);
  } else {
    resultSets = [
      {
        id: 1,
        startedAt: input.generatedAt ?? new Date().toISOString(),
        endedAt: null,
        settings,
        timing: {
          handlerDelayMs: timing.handlerDelayMs,
          drawDelayMs: timing.drawDelayMs,
          handlerWorkMs: timing.handlerWorkMs,
          eventHandlerDelayMs: timing.eventHandlerDelayMs,
          eventDrawDelayMs: timing.eventDrawDelayMs,
          eventHandlerWorkMs: timing.eventHandlerWorkMs,
        },
        benchmark,
        pointerEventCount: input.readout.pointerEventCount,
      },
    ];
  }
  return {
    reportVersion: REPORT_VERSION,
    generatedAt: input.generatedAt ?? new Date().toISOString(),
    url: input.url,
    readout: {
      ...input.readout,
      pressure: round(input.readout.pressure, 4),
      tiltX: round(input.readout.tiltX, 2),
      tiltY: round(input.readout.tiltY, 2),
      altitudeAngle: round(input.readout.altitudeAngle, 4),
      azimuthAngle: round(input.readout.azimuthAngle, 4),
      twist: round(input.readout.twist, 2),
      eventsPerSecond: round(input.readout.eventsPerSecond, 1) ?? 0,
      coalescedSamplesPerEvent: round(input.readout.coalescedSamplesPerEvent, 2),
    },
    buttonLog: input.buttonLog.map((e) => ({ ...e, buttonNames: [...e.buttonNames] })),
    timing,
    benchmark,
    capabilities: { ...input.capabilities },
    recorder: recording,
    resultSets,
    currentResultSet: resultSets.length,
  };
}

function copyResultSet(rs: ProbeResultSet): ProbeResultSet {
  return {
    ...rs,
    settings: { ...rs.settings },
    timing: {
      handlerDelayMs: { ...rs.timing.handlerDelayMs },
      drawDelayMs: { ...rs.timing.drawDelayMs },
      handlerWorkMs: { ...rs.timing.handlerWorkMs },
      eventHandlerDelayMs: { ...rs.timing.eventHandlerDelayMs },
      eventDrawDelayMs: { ...rs.timing.eventDrawDelayMs },
      eventHandlerWorkMs: { ...rs.timing.eventHandlerWorkMs },
    },
    benchmark: copyBenchmark(rs.benchmark),
  };
}

/**
 * Serialise the report as pretty JSON, including the full recording. This is
 * what "Download report" and "Download recording" write.
 */
export function reportToJson(report: ProbeReport): string {
  return JSON.stringify(report, null, 2);
}

/**
 * Serialise the report for the clipboard: the recorded samples are left out
 * (the copied JSON says so) because a tablet recording can be megabytes.
 * Download report / Download recording always carry the full samples.
 */
export function reportToCopyJson(report: ProbeReport): string {
  const compact: ProbeReport = {
    ...report,
    recorder: {
      version: report.recorder.version,
      units: report.recorder.units,
      strokes: [],
      hoverSamples: [],
      strokeCount: report.recorder.strokeCount,
      sampleCount: report.recorder.sampleCount,
      hoverSampleCount: report.recorder.hoverSampleCount,
    },
  };
  // Keep the explicit marker next to the counts so a reader of the copied text
  // knows the samples exist and where to get them.
  const withNote = {
    ...compact,
    recorder: {
      ...compact.recorder,
      samplesOmitted: true,
      samplesNote: COPY_SAMPLES_NOTE,
    },
  };
  return JSON.stringify(withNote, null, 2);
}

/**
 * Serialise only the recording section (the "Download recording" file): the
 * strokes with every sample, the units, and the switch settings in force.
 */
export function recordingToJson(report: ProbeReport, settings?: ProbeSettingsSnapshot): string {
  const lastSet = report.resultSets[report.resultSets.length - 1] ?? null;
  return JSON.stringify(
    {
      recordingVersion: report.recorder.version,
      generatedAt: report.generatedAt,
      url: report.url,
      units: report.recorder.units,
      settings: settings ?? lastSet?.settings ?? null,
      strokes: report.recorder.strokes,
      hoverSamples: report.recorder.hoverSamples,
      strokeCount: report.recorder.strokeCount,
      sampleCount: report.recorder.sampleCount,
      hoverSampleCount: report.recorder.hoverSampleCount,
    },
    null,
    2,
  );
}

/** Suggested file name, e.g. probe-report-2026-12-24T15-00-00.json. */
export function reportFileName(generatedAt: string): string {
  const safe = generatedAt.replace(/[:.]/g, '-');
  return `probe-report-${safe}.json`;
}

/** Suggested file name for the recording-only download. */
export function recordingFileName(generatedAt: string): string {
  const safe = generatedAt.replace(/[:.]/g, '-');
  return `probe-recording-${safe}.json`;
}

/** Check that a report carrying results is complete enough to be useful. */
export function reportHasResults(report: ProbeReport | null | undefined): report is ProbeReport {
  if (!report) return false;
  return (
    typeof report.reportVersion === 'number' &&
    report.readout !== undefined &&
    report.timing !== undefined &&
    report.capabilities !== undefined &&
    report.recorder !== undefined &&
    Array.isArray(report.resultSets)
  );
}
