// Tablet probe page. Plain TypeScript, no Svelte, no engine dependency.
// Everything here is measured locally; nothing is sent over the network.

import './probe.css';
import { drawVariableWidthStroke, type Ctx2D } from '../lib/tiles';
import { RateCounter, round, summarize } from '../lib/stats';
import {
  buildReport,
  recordingFileName,
  recordingToJson,
  reportFileName,
  reportToCopyJson,
  reportToJson,
  type ButtonLogEntry,
  type ProbeReadoutSnapshot,
  type ProbeReport,
  type ProbeResultSet,
  type ProbeSettingsSnapshot,
  type TileBenchmarkResult,
} from '../lib/report';
import {
  RecorderCanvas,
  RECORDING_VERSION,
  type CanvasGeometry,
  type RecordingStroke,
} from '../lib/recorder';
import { CHECKLIST_ITEM_TEXT, checklistDoneCount, checklistState, type ChecklistFacts } from '../lib/checklist';
import { gatherCapabilities, formatTri } from './capabilities';
import { runTileBenchmark } from './bench';

interface ProbeSettings {
  desynchronized: boolean;
  rawUpdate: boolean;
  coalesced: boolean;
  predicted: boolean;
}

const settings: ProbeSettings = {
  desynchronized: true,
  rawUpdate: true,
  coalesced: true,
  predicted: true,
};

type PointerSource = 'pointerrawupdate' | 'pointermove';
const POINTER_RAW_SUPPORTED =
  typeof window !== 'undefined' && ('onpointerrawupdate' in window || 'onpointerrawupdate' in HTMLElement.prototype);

/** The single pointer stream in use: pointerrawupdate when on and supported, else pointermove. */
function activePointerSource(): PointerSource {
  return settings.rawUpdate && POINTER_RAW_SUPPORTED ? 'pointerrawupdate' : 'pointermove';
}

function settingsSnapshot(): ProbeSettingsSnapshot {
  return {
    desynchronized: settings.desynchronized,
    rawUpdate: settings.rawUpdate,
    coalesced: settings.coalesced,
    predicted: settings.predicted,
    pointerSource: activePointerSource(),
  };
}

// ---------------------------------------------------------------------------
// State
// ---------------------------------------------------------------------------

interface LiveState {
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
  coalescedSamplesPerEvent: number | null;
  pointercancelCount: number;
  pointerEventCount: number;
}

const live: LiveState = {
  pointerType: null,
  pressure: null,
  tiltX: null,
  tiltY: null,
  altitudeAngle: null,
  azimuthAngle: null,
  twist: null,
  button: null,
  buttons: null,
  hoverSeen: false,
  eraserEndSeen: false,
  contextmenuEvents: 0,
  coalescedSamplesPerEvent: null,
  pointercancelCount: 0,
  pointerEventCount: 0,
};

const buttonLog: ButtonLogEntry[] = [];
const MAX_LOG_ROWS = 200;
let lastLoggedButtons = 0;

const rateCounter = new RateCounter(1000);

/** Timing arrays of the current result set. */
interface TimingArrays {
  handlerDelayMs: number[];
  drawDelayMs: number[];
  handlerWorkMs: number[];
  eventHandlerDelayMs: number[];
  eventDrawDelayMs: number[];
  eventHandlerWorkMs: number[];
}

function emptyTiming(): TimingArrays {
  return {
    handlerDelayMs: [],
    drawDelayMs: [],
    handlerWorkMs: [],
    eventHandlerDelayMs: [],
    eventDrawDelayMs: [],
    eventHandlerWorkMs: [],
  };
}

const timing: TimingArrays = emptyTiming();
const MAX_TIMING_SAMPLES = 4000;

/** Checklist facts observed so far. */
const facts: ChecklistFacts = {
  drawnSamples: 0,
  hoverSeen: false,
  barrelWhileHovering: false,
  barrelWhileDrawing: false,
  eraserEndSeen: false,
  palmWhileWriting: false,
  benchmarkRan: false,
  reportDownloaded: false,
};

// Result sets: one per combination of switches. Changing a switch starts a new
// set so runs with different settings can be compared in one report.
interface ResultSet {
  id: number;
  startedAt: string;
  endedAt: string | null;
  settings: ProbeSettingsSnapshot;
  timing: TimingArrays;
  benchmark: TileBenchmarkResult | null;
  pointerEventCount: number;
}

const resultSets: ResultSet[] = [];
let resultSetCounter = 0;

function startResultSet(): ResultSet {
  const previous = resultSets[resultSets.length - 1];
  if (previous && previous.endedAt === null) {
    previous.endedAt = new Date().toISOString();
    previous.timing = { ...timing, ...copyTimingArrays(timing) };
  }
  resultSetCounter += 1;
  const set: ResultSet = {
    id: resultSetCounter,
    startedAt: new Date().toISOString(),
    endedAt: null,
    settings: settingsSnapshot(),
    timing,
    benchmark: null,
    pointerEventCount: 0,
  };
  resultSets.push(set);
  return set;
}

function copyTimingArrays(t: TimingArrays): TimingArrays {
  return {
    handlerDelayMs: t.handlerDelayMs.slice(),
    drawDelayMs: t.drawDelayMs.slice(),
    handlerWorkMs: t.handlerWorkMs.slice(),
    eventHandlerDelayMs: t.eventHandlerDelayMs.slice(),
    eventDrawDelayMs: t.eventDrawDelayMs.slice(),
    eventHandlerWorkMs: t.eventHandlerWorkMs.slice(),
  };
}

/** Reset the current set's timing arrays to empty. */
function resetTiming(): void {
  for (const key of Object.keys(timing) as Array<keyof TimingArrays>) {
    timing[key] = [];
  }
}

// Recorders for the two drawing surfaces. Every sample is CSS px relative to
// its own canvas, and each stroke stores that canvas's CSS size and DPR.
const probeRecorder = new RecorderCanvas('probe-canvas');
const canvasRecorder = new RecorderCanvas('recorder-canvas');
const recorder = {
  active: false,
  get sessions(): RecordingStroke[] {
    return [...probeRecorder.strokes, ...canvasRecorder.strokes].sort((a, b) =>
      a.startedAt < b.startedAt ? -1 : a.startedAt > b.startedAt ? 1 : 0,
    );
  },
  get hoverSamples() {
    return [...probeRecorder.hoverSamples, ...canvasRecorder.hoverSamples];
  },
};

// ---------------------------------------------------------------------------
// DOM construction (single template; large touch targets)
// ---------------------------------------------------------------------------

function el<K extends keyof HTMLElementTagNameMap>(
  tag: K,
  attrs: Record<string, string> = {},
  children: Array<Node | string> = [],
): HTMLElementTagNameMap[K] {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    node.setAttribute(k, v);
  }
  for (const c of children) {
    node.append(typeof c === 'string' ? document.createTextNode(c) : c);
  }
  return node;
}

const root = document.getElementById('probe-root');
if (!root) throw new Error('#probe-root not found');

const header = el('header', { class: 'probe-header' }, [
  el('h1', {}, ['Rnote tablet probe']),
  el('a', { href: '/index.html' }, ['Back to app']),
]);

const warnings = el('div', { class: 'warning-box' });
if (!window.isSecureContext) {
  warnings.textContent =
    'This page is on plain HTTP (not a secure context). pointerrawupdate, OPFS private storage, ' +
    'file pickers and the clipboard API need HTTPS. Measurements still work, but those rows will read "not available".';
  warnings.style.display = '';
} else {
  warnings.style.display = 'none';
}

let probeCanvas: HTMLCanvasElement = el('canvas', { id: 'probe-canvas', 'aria-label': 'Drawing area' });
const drawWrap = el('div', { class: 'draw-wrap' }, [probeCanvas]);

// Rebuild the canvas (only for the desynchronized option, which is fixed at
// context creation); the fresh element replaces the old one inside drawWrap.
function replaceWithFreshCanvas(): void {
  const fresh = el('canvas', { id: 'probe-canvas', 'aria-label': 'Drawing area' });
  // Drop the old canvas's pointer-source binding before replacing it.
  unbindPointerSource(probeCanvas);
  drawWrap.replaceChildren(fresh);
  probeCanvas = fresh;
  attachCanvasHandlers();
  initContext();
  applyPredictionCanvas();
  refreshDesyncCapability();
}

// Switches --------------------------------------------------------------
function makeToggle(key: keyof ProbeSettings, label: string, hint: string): HTMLElement {
  const input = el('input', { type: 'checkbox', 'data-setting': key }) as HTMLInputElement;
  input.checked = settings[key];
  input.addEventListener('change', () => {
    settings[key] = input.checked;
    // Changing a switch starts a new result set so runs can be compared.
    startResultSet();
    if (key === 'desynchronized') {
      replaceWithFreshCanvas();
    }
    if (key === 'rawUpdate') {
      applyPointerSource();
      setReadout('pointerSource', activePointerSource(), 'ok');
    }
    if (key === 'predicted') {
      applyPredictionCanvas();
    }
    refreshResultSets();
  });
  return el('label', { class: 'toggle' }, [input, el('span', { class: 'toggle-label' }, [label, el('br', {}), el('small', { class: 'note' }, [hint])])]);
}

const settingsGrid = el('div', { class: 'settings-grid' }, [
  makeToggle('desynchronized', 'desynchronized canvas', 'low-latency 2D context (recreates canvas)'),
  makeToggle('rawUpdate', 'pointerrawupdate', 'raw events instead of pointermove (changes immediately)'),
  makeToggle('coalesced', 'coalesced events', 'getCoalescedEvents() samples'),
  makeToggle(
    'predicted',
    'predicted points',
    'getPredictedEvents() samples on a separate overlay canvas above the drawing; ' +
      'an element above the canvas can disable low-latency mode, so the overlay exists only while this is on',
  ),
]);

// Checklist -------------------------------------------------------------
const checklistBox = el('ol', { class: 'checklist', 'data-checklist': '' });
const checklistItemsEls = new Map<string, HTMLElement>();
for (const item of CHECKLIST_ITEM_TEXT) {
  const li = el('li', { class: 'checklist-item', 'data-check-id': item.id }, [
    el('span', { class: 'check-mark', 'aria-hidden': 'true' }, ['○']),
    el('span', { class: 'check-text' }, [item.text]),
  ]);
  checklistItemsEls.set(item.id, li);
  checklistBox.append(li);
}
const checklistSummary = el('div', { class: 'status-line', 'data-checklist-summary': '' }, ['0 of 7 done']);

function refreshChecklist(): void {
  const state = checklistState(facts);
  for (const item of CHECKLIST_ITEM_TEXT) {
    const li = checklistItemsEls.get(item.id);
    if (!li) continue;
    const done = state[item.id] === true;
    li.classList.toggle('done', done);
    li.setAttribute('data-done', done ? 'true' : 'false');
    const mark = li.querySelector('.check-mark');
    if (mark) mark.textContent = done ? '✓' : '○';
  }
  checklistSummary.textContent = `${checklistDoneCount(state)} of ${CHECKLIST_ITEM_TEXT.length} done`;
}

// Readout ---------------------------------------------------------------
interface ReadoutRow {
  key: keyof LiveState | 'eventsPerSecond' | 'pointerSource' | 'predictionOverlay';
  label: string;
}
const readoutRows: ReadoutRow[] = [
  { key: 'pointerType', label: 'pointerType' },
  { key: 'pressure', label: 'pressure' },
  { key: 'tiltX', label: 'tiltX' },
  { key: 'tiltY', label: 'tiltY' },
  { key: 'altitudeAngle', label: 'altitudeAngle' },
  { key: 'azimuthAngle', label: 'azimuthAngle' },
  { key: 'twist', label: 'twist' },
  { key: 'button', label: 'button' },
  { key: 'buttons', label: 'buttons' },
  { key: 'hoverSeen', label: 'hover seen' },
  { key: 'eraserEndSeen', label: 'eraser end seen' },
  { key: 'contextmenuEvents', label: 'contextmenu events' },
  { key: 'eventsPerSecond', label: 'events / s' },
  { key: 'coalescedSamplesPerEvent', label: 'coalesced / event' },
  { key: 'pointercancelCount', label: 'pointercancel count' },
  { key: 'pointerSource', label: 'pointer source' },
  { key: 'predictionOverlay', label: 'prediction overlay' },
];

const readoutGrid = el('div', { class: 'readout-grid' });
const readoutCells = new Map<string, HTMLElement>();
for (const row of readoutRows) {
  const value = el('div', { class: 'v', 'data-readout': row.key }, ['—']);
  const item = el('div', { class: 'readout-item' }, [
    el('div', { class: 'k' }, [row.label]),
    value,
  ]);
  readoutCells.set(row.key, item);
  readoutGrid.append(item);
}

function setReadout(key: string, text: string, state?: 'ok' | 'warn' | 'plain'): void {
  const cell = readoutCells.get(key);
  if (!cell) return;
  const valueEl = cell.querySelector('.v');
  if (valueEl) valueEl.textContent = text;
  cell.classList.remove('ok', 'warn');
  if (state === 'ok' || state === 'warn') cell.classList.add(state);
}

function refreshReadout(): void {
  const fmt = (v: number | null, digits = 3) => (v === null || !Number.isFinite(v) ? '—' : v.toFixed(digits));
  setReadout('pointerType', live.pointerType ?? '—');
  setReadout('pressure', fmt(live.pressure));
  setReadout('tiltX', fmt(live.tiltX, 1));
  setReadout('tiltY', fmt(live.tiltY, 1));
  setReadout('altitudeAngle', fmt(live.altitudeAngle, 3));
  setReadout('azimuthAngle', fmt(live.azimuthAngle, 3));
  setReadout('twist', fmt(live.twist, 1));
  setReadout('button', live.button === null ? '—' : String(live.button));
  setReadout('buttons', live.buttons === null ? '—' : String(live.buttons));
  setReadout('hoverSeen', live.hoverSeen ? 'yes' : 'no', live.hoverSeen ? 'ok' : 'plain');
  setReadout('eraserEndSeen', live.eraserEndSeen ? 'yes' : 'no', live.eraserEndSeen ? 'ok' : 'plain');
  setReadout('contextmenuEvents', String(live.contextmenuEvents));
  setReadout('eventsPerSecond', rateCounter.rate().toFixed(1));
  setReadout(
    'coalescedSamplesPerEvent',
    live.coalescedSamplesPerEvent === null ? 'not available' : live.coalescedSamplesPerEvent.toFixed(2),
  );
  setReadout('pointercancelCount', String(live.pointercancelCount));
  setReadout('pointerSource', activePointerSource(), 'ok');
  refreshPredictionState();
}

const logBox = el('div', { class: 'log-box', 'aria-label': 'Button and contextmenu event log' }, [
  el('div', { class: 'log-empty' }, ['No button or contextmenu events yet.']),
]);
const logRows: HTMLElement[] = [];

function buttonNames(e: MouseEvent): string[] {
  const names: string[] = [];
  // MouseEvent.button / buttons bit meanings for pen input.
  if (e.buttons & 1) names.push('tip(1)');
  if (e.buttons & 2) names.push('barrel/secondary(2)');
  if (e.buttons & 4) names.push('tertiary(4)');
  if (e.buttons & 32) names.push('eraser(32)');
  if (e.button === 0) names.push('button0:tip');
  if (e.button === 1) names.push('button1:middle');
  if (e.button === 2) names.push('button2:barrel');
  if (e.button === 5) names.push('button5:eraser');
  return names;
}

function appendLog(type: string, e: MouseEvent, pointerType: string): void {
  const entry: ButtonLogEntry = {
    timeStamp: round(e.timeStamp, 2) ?? 0,
    type,
    pointerType,
    button: e.button,
    buttons: e.buttons,
    buttonNames: buttonNames(e),
    x: Math.round(e.offsetX * 10) / 10,
    y: Math.round(e.offsetY * 10) / 10,
    pressure: round((e as PointerEvent).pressure ?? 0, 3) ?? 0,
  };
  buttonLog.push(entry);
  if (buttonLog.length > MAX_LOG_ROWS) buttonLog.shift();

  if (logRows.length === 0) {
    logBox.replaceChildren();
  }
  const row = el('div', { class: 'log-row' }, [
    el('span', {}, [entry.type]),
    el('span', {}, [entry.buttonNames.length ? entry.buttonNames.join(', ') : '—']),
    el('span', {}, [`t=${entry.timeStamp} button=${entry.button} buttons=${entry.buttons} p=${entry.pressure}`]),
  ]);
  logBox.append(row);
  logRows.push(row);
  while (logRows.length > MAX_LOG_ROWS) {
    const first = logRows.shift();
    first?.remove();
  }
  logBox.scrollTop = logBox.scrollHeight;
}

// Timing readout --------------------------------------------------------
const timingCells = el('div', { class: 'bench-grid' });
const timingKeys = [
  'handlerDelayMs',
  'drawDelayMs',
  'handlerWorkMs',
  'eventHandlerDelayMs',
  'eventDrawDelayMs',
  'eventHandlerWorkMs',
] as const;
const timingLabels: Record<string, string> = {
  handlerDelayMs: 'per sample: event.timeStamp → handler',
  drawDelayMs: 'per sample: event.timeStamp → end of drawing',
  handlerWorkMs: 'per sample: handler entry → end of drawing',
  eventHandlerDelayMs: 'per event: event.timeStamp → handler',
  eventDrawDelayMs: 'per event: event.timeStamp → end of drawing',
  eventHandlerWorkMs: 'per event: handler entry → end of drawing',
};
for (const key of timingKeys) {
  timingCells.append(
    el('div', { class: 'readout-item' }, [
      el('div', { class: 'k' }, [timingLabels[key] ?? key]),
      el('div', { class: 'v', 'data-timing': key }, ['—']),
    ]),
  );
}
const timingResetButton = el('button', { type: 'button', 'data-timing-reset': '' }, ['Reset timing']) as HTMLButtonElement;
timingResetButton.addEventListener('click', () => {
  resetTiming();
  refreshTiming();
});

function refreshTiming(): void {
  for (const key of timingKeys) {
    const s = summarizeOf(timing[key]);
    const valueEl = timingCells.querySelector(`[data-timing="${key}"]`);
    if (!valueEl) continue;
    if (s.count === 0) {
      valueEl.textContent = '— (draw with a pen first)';
    } else {
      valueEl.textContent = `median ${(s.median ?? 0).toFixed(2)} ms · p95 ${(s.p95 ?? 0).toFixed(2)} ms · max ${(s.max ?? 0).toFixed(2)} ms (n=${s.count})`;
    }
  }
}

// Canvas handling -------------------------------------------------------
let ctx: CanvasRenderingContext2D | null = null;
let desyncReported: boolean | null = null;
let activePointerId: number | null = null;
/** Pointer type of the pointer currently drawing (to detect a palm touch). */
let activePointerType: string | null = null;
let strokePoints: Array<{ x: number; y: number; w: number }> = [];

function probeGeometry(): CanvasGeometry {
  const rect = probeCanvas.getBoundingClientRect();
  const dpr = window.devicePixelRatio || 1;
  return { left: rect.left, top: rect.top, cssWidth: rect.width, cssHeight: rect.height, devicePixelRatio: dpr };
}

function cssSizeToPixels(): { w: number; h: number } {
  const rect = probeCanvas.getBoundingClientRect();
  const dpr = window.devicePixelRatio || 1;
  return { w: Math.max(1, Math.round(rect.width * dpr)), h: Math.max(1, Math.round(rect.height * dpr)) };
}

function sizeCanvas(): void {
  const { w, h } = cssSizeToPixels();
  if (probeCanvas.width !== w || probeCanvas.height !== h) {
    probeCanvas.width = w;
    probeCanvas.height = h;
  }
}

function initContext(): void {
  sizeCanvas();
  ctx = probeCanvas.getContext('2d', { desynchronized: settings.desynchronized }) as CanvasRenderingContext2D | null;
  desyncReported = null;
  if (ctx) {
    const attrs = ctx.getContextAttributes?.() as CanvasRenderingContext2DSettings | undefined;
    desyncReported = typeof attrs?.desynchronized === 'boolean' ? attrs.desynchronized : null;
    ctx.lineCap = 'round';
    ctx.lineJoin = 'round';
  }
}

/** Pointer position in the drawing canvas backing-store pixels. */
function toCanvasPoint(e: PointerEvent): { x: number; y: number } {
  const rect = probeCanvas.getBoundingClientRect();
  const scaleX = probeCanvas.width / Math.max(1, rect.width);
  const scaleY = probeCanvas.height / Math.max(1, rect.height);
  return { x: (e.clientX - rect.left) * scaleX, y: (e.clientY - rect.top) * scaleY };
}

function strokeWidthFor(e: PointerEvent, baseCss = 6): number {
  const dpr = window.devicePixelRatio || 1;
  const pressure = e.pointerType === 'pen' ? Math.max(0.05, e.pressure || 0.5) : 0.5;
  return baseCss * dpr * (0.35 + pressure * 1.3);
}

function drawStrokeSegment(a: { x: number; y: number; w: number }, b: { x: number; y: number; w: number }): void {
  if (!ctx) return;
  drawVariableWidthStroke(ctx as unknown as Ctx2D, { samples: scrambleWidth(a, b) }, '#1d4a8f');
}

function scrambleWidth(a: { x: number; y: number; w: number }, b: { x: number; y: number; w: number }) {
  return [
    { x: a.x, y: a.y, w: a.w },
    { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2, w: (a.w + b.w) / 2 },
    { x: b.x, y: b.y, w: b.w },
  ];
}

// ---------------------------------------------------------------------------
// Prediction overlay: a separate transparent canvas above the drawing area.
// It exists only while prediction is switched on, because an element above
// the canvas can disable low-latency (desynchronized) mode.
// ---------------------------------------------------------------------------

let predictionCanvas: HTMLCanvasElement | null = null;
let predictionCtx: CanvasRenderingContext2D | null = null;

function applyPredictionCanvas(): void {
  if (settings.predicted) {
    if (!predictionCanvas) {
      predictionCanvas = el('canvas', {
        id: 'prediction-canvas',
        'aria-hidden': 'true',
        'aria-label': 'Predicted points overlay',
      });
      predictionCanvas.style.pointerEvents = 'none';
      predictionCanvas.style.position = 'absolute';
      predictionCanvas.style.inset = '0';
      predictionCanvas.style.width = '100%';
      predictionCanvas.style.height = '100%';
      predictionCtx = predictionCanvas.getContext('2d');
    }
    sizePredictionCanvas();
    // Keep the overlay above whichever probe canvas is currently mounted.
    if (predictionCanvas.parentElement !== drawWrap) drawWrap.append(predictionCanvas);
    drawWrap.append(predictionCanvas);
  } else if (predictionCanvas) {
    predictionCanvas.remove();
    predictionCanvas = null;
    predictionCtx = null;
  }
  refreshPredictionState();
}

/** Keep the prediction readout row in step with whether the overlay exists. */
function refreshPredictionState(): void {
  setReadout(
    'predictionOverlay',
    predictionCanvas ? 'on (overlay canvas present)' : 'off (no overlay element)',
    predictionCanvas ? 'ok' : 'plain',
  );
}

function sizePredictionCanvas(): void {
  if (!predictionCanvas) return;
  const { w, h } = cssSizeToPixels();
  if (predictionCanvas.width !== w || predictionCanvas.height !== h) {
    predictionCanvas.width = w;
    predictionCanvas.height = h;
  }
}

function clearPrediction(): void {
  if (!predictionCtx || !predictionCanvas) return;
  predictionCtx.clearRect(0, 0, predictionCanvas.width, predictionCanvas.height);
}

function predictedSamples(e: PointerEvent): PointerEvent[] {
  if (!settings.predicted || typeof e.getPredictedEvents !== 'function') return [];
  try {
    return e.getPredictedEvents() ?? [];
  } catch {
    return [];
  }
}

/**
 * Draw the predicted points on the overlay canvas: cleared for every event,
 * connected to the last real point as a line, and never touching the ink.
 */
function drawPredicted(e: PointerEvent, lastReal: { x: number; y: number } | null, drawing: boolean): void {
  clearPrediction();
  if (!drawing || !predictionCtx || !predictionCanvas) return;
  const predicted = predictedSamples(e);
  if (predicted.length === 0) return;
  const pctx = predictionCtx;
  const points = predicted.map((p) => toCanvasPoint(p));
  pctx.lineCap = 'round';
  pctx.lineJoin = 'round';
  pctx.strokeStyle = 'rgba(29, 74, 143, 0.35)';
  pctx.lineWidth = Math.max(1, strokeWidthFor(e) * 0.8);
  pctx.beginPath();
  if (lastReal) pctx.moveTo(lastReal.x, lastReal.y);
  else pctx.moveTo(points[0]!.x, points[0]!.y);
  for (const pt of points) pctx.lineTo(pt.x, pt.y);
  pctx.stroke();
}

// One handler for every pointer sample (coalesced or not).
function processSample(
  e: PointerEvent,
  eventTimeStamp: number,
  handlerEntry: number,
  /** Whether this sample is part of drawing, so timing is recorded. */
  recordTiming: boolean,
): void {
  if (e.pointerType) live.pointerType = e.pointerType;
  live.pressure = e.pressure;
  live.tiltX = e.tiltX ?? null;
  live.tiltY = e.tiltY ?? null;
  live.altitudeAngle = e.altitudeAngle ?? null;
  live.azimuthAngle = e.azimuthAngle ?? null;
  live.twist = e.twist ?? null;
  live.button = e.button;
  live.buttons = e.buttons;

  if (e.pointerType === 'pen' && e.buttons === 0) {
    live.hoverSeen = true;
    facts.hoverSeen = true;
  }
  const isBarrel = (e.buttons & 2) !== 0;
  if (isBarrel && (e.buttons & 1) === 0 && e.pointerType === 'pen') facts.barrelWhileHovering = true;
  if (isBarrel && (e.buttons & 1) !== 0) facts.barrelWhileDrawing = true;
  if ((e.buttons & 32) !== 0) {
    live.eraserEndSeen = true;
    facts.eraserEndSeen = true;
  }

  const point = toCanvasPoint(e);
  const width = strokeWidthFor(e);
  const isDrawing = activePointerId === e.pointerId && (e.buttons & 1) !== 0;
  if (isDrawing) facts.drawnSamples++;

  const drawStart = performance.now();
  if (isDrawing || e.type === 'pointerdown') {
    const previous = strokePoints[strokePoints.length - 1];
    const current = { x: point.x, y: point.y, w: width };
    if (previous) {
      drawStrokeSegment(previous, current);
    } else if (ctx) {
      drawVariableWidthStroke(ctx as unknown as Ctx2D, { samples: [current] }, '#1d4a8f');
    }
    strokePoints.push(current);
  }
  const drawEnd = performance.now();

  if (recordTiming) {
    pushSampleTiming(eventTimeStamp, handlerEntry, drawStart, drawEnd);
  }

  // Log every button change plus contextmenu (logged in its own listener).
  const isButtonEvent =
    e.type === 'pointerdown' ||
    e.type === 'pointerup' ||
    e.type === 'pointermove' ||
    e.type === 'pointercancel';
  const buttonChanged = e.buttons !== lastLoggedButtons;
  if (isButtonEvent && (e.button !== -1 || buttonChanged)) {
    appendLog(e.type, e, e.pointerType);
  }
  if (isButtonEvent) lastLoggedButtons = e.buttons;
}

function pushTimed(list: number[], value: number): void {
  if (!Number.isFinite(value)) return;
  list.push(value);
  if (list.length > MAX_TIMING_SAMPLES) list.shift();
}

/** Per coalesced-sample timing. */
function pushSampleTiming(eventTimeStamp: number, handlerEntry: number, drawStart: number, drawEnd: number): void {
  pushTimed(timing.handlerDelayMs, handlerEntry - eventTimeStamp);
  pushTimed(timing.drawDelayMs, drawEnd - eventTimeStamp);
  pushTimed(timing.handlerWorkMs, drawEnd - drawStart);
}

/** Per-event timing: once for every pointer event, not once per sample. */
function pushEventTiming(eventTimeStamp: number, handlerEntry: number, drawEnd: number): void {
  pushTimed(timing.eventHandlerDelayMs, handlerEntry - eventTimeStamp);
  pushTimed(timing.eventDrawDelayMs, drawEnd - eventTimeStamp);
  pushTimed(timing.eventHandlerWorkMs, drawEnd - handlerEntry);
}

function eventSamples(e: PointerEvent): PointerEvent[] {
  // getCoalescedEvents returns the samples merged into this pointermove.
  if (settings.coalesced && typeof e.getCoalescedEvents === 'function') {
    try {
      const coalesced = e.getCoalescedEvents();
      if (coalesced && coalesced.length > 0) return coalesced;
    } catch {
      /* fall through to the event itself */
    }
  }
  return [e];
}

function countEvent(): void {
  live.pointerEventCount++;
  rateCounter.add(performance.now());
  const current = resultSets[resultSets.length - 1];
  if (current) current.pointerEventCount++;
}

function handleMove(e: PointerEvent, handlerEntry: number): void {
  countEvent();
  const samples = eventSamples(e);
  live.coalescedSamplesPerEvent =
    live.coalescedSamplesPerEvent === null
      ? samples.length
      : live.coalescedSamplesPerEvent * 0.8 + samples.length * 0.2;

  const drawing = activePointerId === e.pointerId && (e.buttons & 1) !== 0;

  // Record the whole pointer stream (including hovers) on the probe surface.
  if (recorder.active) {
    const geometry = probeGeometry();
    for (const sample of samples) {
      probeRecorder.pointerMove(sample, geometry, e.pointerId);
    }
  }

  let lastReal: { x: number; y: number } | null = strokePoints.length > 0 ? strokePoints[strokePoints.length - 1]! : null;
  for (const sample of samples) {
    processSample(sample, sample.timeStamp, handlerEntry, drawing);
    if (strokePoints.length > 0) lastReal = strokePoints[strokePoints.length - 1]!;
  }
  const drawEnd = performance.now();
  if (drawing) pushEventTiming(e.timeStamp, handlerEntry, drawEnd);
  drawPredicted(e, lastReal, drawing);

  scheduleReadout();
}

// The pointer stream: exactly one of pointerrawupdate / pointermove is
// attached at a time to each surface that follows the move stream (the probe
// canvas and the recorder canvas). Switching the source detaches the other
// immediately, so there is never a second listener to deduplicate against.
interface SourceBinding {
  target: EventTarget;
  handler: (e: PointerEvent) => void;
}
const sourceBindings: SourceBinding[] = [];
let activeSource: PointerSource | null = null;

function bindPointerSource(target: EventTarget, handler: (e: PointerEvent) => void): void {
  for (let i = sourceBindings.length - 1; i >= 0; i--) {
    if (sourceBindings[i]!.target === target) {
      if (activeSource) target.removeEventListener(activeSource, sourceBindings[i]!.handler as EventListener);
      sourceBindings.splice(i, 1);
    }
  }
  sourceBindings.push({ target, handler });
  if (activeSource) target.addEventListener(activeSource, handler as EventListener, { passive: false });
}

function unbindPointerSource(target: EventTarget): void {
  for (let i = sourceBindings.length - 1; i >= 0; i--) {
    if (sourceBindings[i]!.target === target) {
      if (activeSource) target.removeEventListener(activeSource, sourceBindings[i]!.handler as EventListener);
      sourceBindings.splice(i, 1);
    }
  }
}

/** Make the active pointer source take effect immediately. */
function applyPointerSource(): void {
  const next = activePointerSource();
  if (next === activeSource) return;
  for (const b of sourceBindings) {
    if (activeSource) b.target.removeEventListener(activeSource, b.handler as EventListener);
    b.target.addEventListener(next, b.handler as EventListener, { passive: false });
  }
  activeSource = next;
  refreshPointerSourceCapability();
}

function onSourceEvent(e: PointerEvent): void {
  handleMove(e, performance.now());
}

function refreshPointerSourceCapability(): void {
  capabilities = { ...capabilities, pointerrawupdate: POINTER_RAW_SUPPORTED };
  renderCapabilities();
}

function attachCanvasHandlers(): void {
  // Only one pointer stream is listened to: pointerrawupdate when the switch
  // is on and the browser supports it, otherwise pointermove. No second
  // listener exists to deduplicate against.
  applyPointerSource();
  bindPointerSource(probeCanvas, onSourceEvent);

  probeCanvas.addEventListener(
    'pointerdown',
    (e: PointerEvent) => {
      const entry = performance.now();
      countEvent();
      if (activePointerId !== null && activePointerId !== e.pointerId) {
        // Only one drawing pointer at a time; palm touches are ignored but
        // recorded as a palm-rest fact for the checklist.
        if (e.pointerType === 'touch') {
          if (activePointerType === 'pen') facts.palmWhileWriting = true;
          return;
        }
      }
      activePointerId = e.pointerId;
      activePointerType = e.pointerType;
      strokePoints = [];
      try {
        probeCanvas.setPointerCapture?.(e.pointerId);
      } catch {
        // Synthetic or already-lifted pointers (and some devices) reject
        // capture; drawing still works without it.
      }
      e.preventDefault();
      if (recorder.active) probeRecorder.pointerDown(e, probeGeometry());
      processSample(e, e.timeStamp, entry, true);
      pushEventTiming(e.timeStamp, entry, performance.now());
      clearPrediction();
      scheduleReadout();
    },
    { passive: false },
  );

  probeCanvas.addEventListener(
    'pointerup',
    (e: PointerEvent) => {
      const entry = performance.now();
      countEvent();
      const wasActive = activePointerId === e.pointerId;
      processSample(e, e.timeStamp, entry, false);
      if (wasActive) {
        pushEventTiming(e.timeStamp, entry, performance.now());
        activePointerId = null;
        activePointerType = null;
        strokePoints = [];
        try {
          probeCanvas.releasePointerCapture?.(e.pointerId);
        } catch {
          // Release can throw when the pointer is already gone; ignore.
        }
        if (recorder.active) probeRecorder.pointerUp(e, probeGeometry());
        updateRecorderState();
      }
      clearPrediction();
      scheduleReadout();
    },
    { passive: false },
  );

  probeCanvas.addEventListener(
    'pointercancel',
    (e: PointerEvent) => {
      live.pointercancelCount++;
      countEvent();
      if (recorder.active) probeRecorder.pointerCancel(e, probeGeometry());
      if (activePointerId === e.pointerId) {
        activePointerId = null;
        activePointerType = null;
        strokePoints = [];
        updateRecorderState();
      }
      clearPrediction();
      e.preventDefault();
      scheduleReadout();
    },
    { passive: false },
  );

  probeCanvas.addEventListener('pointerleave', () => {
    if (activePointerId === null) clearPrediction();
  });

  probeCanvas.addEventListener('pointerenter', (e: PointerEvent) => {
    live.pointerType = e.pointerType || live.pointerType;
    scheduleReadout();
  });

  probeCanvas.addEventListener('contextmenu', (e: MouseEvent) => {
    live.contextmenuEvents++;
    appendLog('contextmenu', e, live.pointerType ?? 'unknown');
    // Keep the browser menu from covering the drawing area on a pen.
    e.preventDefault();
    scheduleReadout();
  });
}

// Readout refresh is throttled to animation frames so heavy pen traffic does
// not spend its time in DOM text updates.
let readoutQueued = false;
function scheduleReadout(): void {
  if (readoutQueued) return;
  readoutQueued = true;
  requestAnimationFrame(() => {
    readoutQueued = false;
    refreshReadout();
    refreshTiming();
    refreshChecklist();
    refreshResultSets();
  });
}

// ---------------------------------------------------------------------------
// Benchmark section
// ---------------------------------------------------------------------------

const onScreenCanvas = el('canvas', { id: 'on-screen-canvas', width: '960', height: '360', 'aria-label': '30 tile placement target' }) as HTMLCanvasElement;
const benchStatus = el('div', { class: 'status-line', 'data-bench-status': '' }, ['Not run yet.']);
const benchGrid = el('div', { class: 'bench-grid' });
const benchRunButton = el('button', { type: 'button', class: 'primary', 'data-bench-run': '' }, ['Run tile benchmark']) as HTMLButtonElement;
const benchClearButton = el('button', { type: 'button', 'data-bench-clear': '' }, ['Clear canvas']) as HTMLButtonElement;

let benchmarkResult: TileBenchmarkResult | null = null;

function renderBench(s: TileBenchmarkResult | null): void {
  benchGrid.replaceChildren();
  if (!s) {
    benchGrid.append(el('div', { class: 'note' }, ['No benchmark results yet.']));
    return;
  }
  const cell = (label: string, value: string) =>
    el('div', { class: 'readout-item' }, [el('div', { class: 'k' }, [label]), el('div', { class: 'v' }, [value])]);
  const fmt = (v: number | null) => (v === null ? '—' : `${v.toFixed(2)} ms`);
  const main = s.mainThread.msPerTile;
  const worker = s.worker.msPerTile;
  benchGrid.append(
    cell('main thread / tile (median)', fmt(main.median)),
    cell('main thread / tile (p95)', fmt(main.p95)),
    cell('worker / tile (median)', fmt(worker.median)),
    cell('worker / tile (p95)', fmt(worker.p95)),
    cell('30 tiles on screen', fmt(s.onScreen30.ms)),
    cell('tiles × strokes × samples', `${s.mainThread.tiles} × ${s.mainThread.strokesPerTile} × ${s.mainThread.samplesPerStroke}`),
  );
}

benchRunButton.addEventListener('click', async () => {
  benchRunButton.disabled = true;
  benchStatus.textContent = 'Running benchmark…';
  try {
    benchmarkResult = await runTileBenchmark(onScreenCanvas, (stage, done, total) => {
      benchStatus.textContent = `Running ${stage}: ${done}/${total}`;
    });
    const current = resultSets[resultSets.length - 1];
    if (current) current.benchmark = benchmarkResult;
    facts.benchmarkRan = true;
    renderBench(benchmarkResult);
    refreshChecklist();
    benchStatus.textContent = benchmarkResult.worker.available
      ? 'Benchmark finished.'
      : `Benchmark finished; worker unavailable: ${benchmarkResult.worker.note ?? 'unknown'}`;
  } catch (err) {
    benchStatus.textContent = `Benchmark failed: ${String(err)}`;
  } finally {
    benchRunButton.disabled = false;
  }
});

benchClearButton.addEventListener('click', () => {
  const c = onScreenCanvas.getContext('2d');
  c?.clearRect(0, 0, onScreenCanvas.width, onScreenCanvas.height);
});

// ---------------------------------------------------------------------------
// Recorder section
// ---------------------------------------------------------------------------

const recorderArea = el('div', { class: 'recorder-area' });
const recorderCanvas = el('canvas', { id: 'recorder-canvas', 'aria-label': 'Recorder drawing area' }) as HTMLCanvasElement;
const recorderStatus = el('div', { class: 'status-line', 'data-recorder-status': '' }, ['Not recording.']);
const recorderToggle = el('button', { type: 'button', class: 'primary', 'data-recorder-toggle': '' }, ['Start recording']) as HTMLButtonElement;
const recorderClear = el('button', { type: 'button', 'data-recorder-clear': '' }, ['Clear recording']) as HTMLButtonElement;

function recorderSampleCount(): number {
  return (
    probeRecorder.strokes.reduce((n, s) => n + s.samples.length, 0) +
    canvasRecorder.strokes.reduce((n, s) => n + s.samples.length, 0) +
    probeRecorder.currentSamples.length +
    canvasRecorder.currentSamples.length
  );
}

function updateRecorderState(): void {
  const strokeCount = recorder.sessions.length;
  recorderStatus.textContent = recorder.active
    ? `Recording: ${probeRecorder.currentSamples.length + canvasRecorder.currentSamples.length} samples in the current stroke, ${strokeCount} finished stroke(s), ${recorder.hoverSamples.length} hover sample(s).`
    : `Not recording. ${strokeCount} stored stroke(s), ${recorderSampleCount()} samples, ${recorder.hoverSamples.length} hover sample(s).`;
}

recorderToggle.addEventListener('click', () => {
  recorder.active = !recorder.active;
  recorderArea.classList.toggle('open', true);
  recorderToggle.textContent = recorder.active ? 'Stop recording' : 'Start recording';
  if (!recorder.active) {
    // Keep a stroke that was still open when recording stopped.
    probeRecorder.finishOpen();
    canvasRecorder.finishOpen();
  }
  updateRecorderState();
});

recorderClear.addEventListener('click', () => {
  probeRecorder.clear();
  canvasRecorder.clear();
  recorderCanvas.getContext('2d')?.clearRect(0, 0, recorderCanvas.width, recorderCanvas.height);
  updateRecorderState();
});

// The recorder canvas is a second drawing surface that captures raw pen
// samples without the probe's drawing work, so the recorded path is clean.
let recActiveId: number | null = null;
let recLast: { x: number; y: number } | null = null;
function recorderGeometry(): { left: number; top: number } {
  const rect = recorderCanvas.getBoundingClientRect();
  return { left: rect.left, top: rect.top };
}
function recorderFullGeometry(): CanvasGeometry {
  const rect = recorderCanvas.getBoundingClientRect();
  return {
    left: rect.left,
    top: rect.top,
    cssWidth: rect.width,
    cssHeight: rect.height,
    devicePixelRatio: window.devicePixelRatio || 1,
  };
}
function recPoint(e: PointerEvent): { x: number; y: number } {
  const rect = recorderCanvas.getBoundingClientRect();
  // Canvas pixels, which are smaller than CSS pixels on high-resolution screens
  return {
    x: (e.clientX - rect.left) * (recorderCanvas.width / Math.max(1, rect.width)),
    y: (e.clientY - rect.top) * (recorderCanvas.height / Math.max(1, rect.height)),
  };
}
recorderCanvas.addEventListener('pointerdown', (e: PointerEvent) => {
  e.preventDefault();
  recActiveId = e.pointerId;
  recLast = recPoint(e);
  try {
    recorderCanvas.setPointerCapture?.(e.pointerId);
  } catch {
    /* capture is optional for the recorder */
  }
  if (recorder.active) {
    canvasRecorder.pointerDown(e, recorderFullGeometry());
    updateRecorderState();
  }
});
// The recorder canvas follows the same single pointer source as the probe.
bindPointerSource(recorderCanvas, (e: PointerEvent) => {
  if (recorder.active) {
    const geometry = recorderGeometry();
    if (recActiveId === e.pointerId || e.buttons === 0) {
      const samples = eventSamples(e);
      for (const s of samples) {
        canvasRecorder.pointerMove(s, geometry, e.pointerId);
      }
    }
  }
  if (recActiveId !== e.pointerId) return;
  const p = recPoint(e);
  const cctx = recorderCanvas.getContext('2d');
  if (cctx && recLast) {
    cctx.strokeStyle = '#1d4a8f';
    cctx.lineWidth = (2 + (e.pressure || 0.5) * 4) * (window.devicePixelRatio || 1);
    cctx.lineCap = 'round';
    cctx.beginPath();
    cctx.moveTo(recLast.x, recLast.y);
    cctx.lineTo(p.x, p.y);
    cctx.stroke();
  }
  recLast = p;
});
const recUp = (e: PointerEvent) => {
  if (recActiveId !== e.pointerId) return;
  recActiveId = null;
  recLast = null;
  try {
    recorderCanvas.releasePointerCapture?.(e.pointerId);
  } catch {
    /* already released */
  }
  if (recorder.active) {
    canvasRecorder.pointerUp(e, recorderGeometry());
    updateRecorderState();
  }
};
const recCancel = (e: PointerEvent) => {
  if (recActiveId !== e.pointerId) return;
  recActiveId = null;
  recLast = null;
  if (recorder.active) {
    canvasRecorder.pointerCancel(e, recorderGeometry());
    updateRecorderState();
  }
};
recorderCanvas.addEventListener('pointerup', recUp);
recorderCanvas.addEventListener('pointercancel', recCancel);
recorderCanvas.addEventListener('contextmenu', (e) => e.preventDefault());

function sizeRecorderCanvas(): void {
  const rect = recorderCanvas.getBoundingClientRect();
  const dpr = window.devicePixelRatio || 1;
  const w = Math.max(1, Math.round(rect.width * dpr));
  const h = Math.max(1, Math.round(rect.height * dpr));
  if (recorderCanvas.width !== w || recorderCanvas.height !== h) {
    recorderCanvas.width = w;
    recorderCanvas.height = h;
  }
}

// ---------------------------------------------------------------------------
// Capability table
// ---------------------------------------------------------------------------

const capTable = el('table', { class: 'cap-table' });
const capTbody = el('tbody');
capTable.append(capTbody);

let capabilities = await gatherCapabilities(settings.desynchronized, null);

function renderCapabilities(): void {
  capTbody.replaceChildren();
  const c = capabilities;
  const rows: Array<[string, string, 'good' | 'bad' | 'plain']> = [
    ['isSecureContext', formatTri(c.isSecureContext), c.isSecureContext ? 'good' : 'bad'],
    ['desynchronized requested', formatTri(c.canvasDesynchronizedRequested), 'plain'],
    ['desynchronized reported', formatTri(c.canvasDesynchronizedReported), c.canvasDesynchronizedReported ? 'good' : 'plain'],
    ['pointerrawupdate', formatTri(c.pointerrawupdate), c.pointerrawupdate ? 'good' : 'bad'],
    ['coalesced events', formatTri(c.coalescedEvents), c.coalescedEvents ? 'good' : 'bad'],
    ['predicted events', formatTri(c.predictedEvents), c.predictedEvents ? 'good' : 'bad'],
    ['navigator.ink', formatTri(c.navigatorInk), c.navigatorInk ? 'good' : 'plain'],
    ['OffscreenCanvas 2D in worker', formatTri(c.offscreenCanvas2DInWorker), c.offscreenCanvas2DInWorker ? 'good' : 'bad'],
    [
      'private file storage',
      c.privateFileStorage === null ? 'not available' : `${c.privateFileStorage ? 'yes' : 'no'}${c.privateFileStorageNote ? ` — ${c.privateFileStorageNote}` : ''}`,
      c.privateFileStorage ? 'good' : 'bad',
    ],
    ['file pickers', formatTri(c.filePickers), c.filePickers ? 'good' : 'bad'],
    ['devicePixelRatio', c.devicePixelRatio === null ? 'not available' : String(c.devicePixelRatio), 'plain'],
    ['screen size', c.screenSize ? `${c.screenSize.width} × ${c.screenSize.height}` : 'not available', 'plain'],
    ['measured refresh rate', c.measuredRefreshRateHz === null ? 'not available' : `${c.measuredRefreshRateHz} Hz`, 'plain'],
    ['hardwareConcurrency', c.hardwareConcurrency === null ? 'not available' : String(c.hardwareConcurrency), 'plain'],
    ['deviceMemory', c.deviceMemory === null ? 'not available' : `${c.deviceMemory} GB`, 'plain'],
    ['user agent', c.userAgent ?? 'not available', 'plain'],
  ];
  for (const [k, v, cls] of rows) {
    const tr = el('tr', {}, [el('th', {}, [k]), el('td', { class: cls }, [v])]);
    capTbody.append(tr);
  }
}
renderCapabilities();

// Re-check the desynchronized attribute after a canvas rebuild.
function refreshDesyncCapability(): void {
  capabilities = { ...capabilities, canvasDesynchronizedRequested: settings.desynchronized, canvasDesynchronizedReported: desyncReported };
  renderCapabilities();
}

// ---------------------------------------------------------------------------
// Report
// ---------------------------------------------------------------------------

const reportButtons = el('div', { class: 'buttons-row' }, [
  (() => {
    const b = el('button', { type: 'button', class: 'primary', 'data-copy-report': '' }, ['Copy report']) as HTMLButtonElement;
    b.addEventListener('click', copyReport);
    return b;
  })(),
  (() => {
    const b = el('button', { type: 'button', 'data-download-report': '' }, ['Download report']) as HTMLButtonElement;
    b.addEventListener('click', downloadReport);
    return b;
  })(),
  (() => {
    const b = el('button', { type: 'button', 'data-download-recording': '' }, ['Download recording']) as HTMLButtonElement;
    b.addEventListener('click', downloadRecording);
    return b;
  })(),
]);
const reportStatus = el('div', { class: 'status-line', 'data-report-status': '' }, ['']);
const reportOutput = el('textarea', { class: 'report-output', readonly: '', 'data-report-output': '', 'aria-label': 'Report JSON' }) as HTMLTextAreaElement;

const resultSetsPanel = el('div', { class: 'result-sets', 'data-result-sets': '' });
const resultSetsBox = el('div', { class: 'result-sets-list' });
resultSetsPanel.append(resultSetsBox);

function refreshResultSets(): void {
  resultSetsBox.replaceChildren();
  if (resultSets.length === 0) {
    resultSetsBox.append(el('div', { class: 'note' }, ['No result sets yet.']));
    return;
  }
  for (const rs of resultSets) {
    const s = rs.settings;
    const sum = (list: number[]) => summarizeOf(list).count;
    resultSetsBox.append(
      el('div', { class: 'result-set-row', 'data-result-set': String(rs.id) }, [
        el(
          'span',
          {},
          [
            `#${rs.id} ${rs.endedAt ? `${rs.startedAt} → ${rs.endedAt}` : `${rs.startedAt} (current)`} ` +
              `source=${s.pointerSource} desync=${s.desynchronized ? 'on' : 'off'} raw=${s.rawUpdate ? 'on' : 'off'} ` +
              `coalesced=${s.coalesced ? 'on' : 'off'} predicted=${s.predicted ? 'on' : 'off'} ` +
              `events=${sum(rs.timing.eventHandlerDelayMs)} samples=${sum(rs.timing.handlerDelayMs)} ` +
              `benchmark=${rs.benchmark ? 'yes' : 'no'}`,
          ],
        ),
      ]),
    );
  }
}

let lastReport: ProbeReport | null = null;

function readoutSnapshot(): ProbeReadoutSnapshot {
  return {
    pointerType: live.pointerType,
    pressure: live.pressure,
    tiltX: live.tiltX,
    tiltY: live.tiltY,
    altitudeAngle: live.altitudeAngle,
    azimuthAngle: live.azimuthAngle,
    twist: live.twist,
    button: live.button,
    buttons: live.buttons,
    hoverSeen: live.hoverSeen,
    eraserEndSeen: live.eraserEndSeen,
    contextmenuEvents: live.contextmenuEvents,
    eventsPerSecond: rateCounter.rate(),
    coalescedSamplesPerEvent: live.coalescedSamplesPerEvent,
    pointercancelCount: live.pointercancelCount,
    pointerEventCount: live.pointerEventCount,
  };
}

function toReportResultSet(rs: ResultSet): ProbeResultSet {
  return {
    id: rs.id,
    startedAt: rs.startedAt,
    endedAt: rs.endedAt,
    settings: rs.settings,
    timing: {
      handlerDelayMs: summarizeOf(rs.timing.handlerDelayMs),
      drawDelayMs: summarizeOf(rs.timing.drawDelayMs),
      handlerWorkMs: summarizeOf(rs.timing.handlerWorkMs),
      eventHandlerDelayMs: summarizeOf(rs.timing.eventHandlerDelayMs),
      eventDrawDelayMs: summarizeOf(rs.timing.eventDrawDelayMs),
      eventHandlerWorkMs: summarizeOf(rs.timing.eventHandlerWorkMs),
    },
    benchmark: rs.benchmark,
    pointerEventCount: rs.pointerEventCount,
  };
}

function currentReport(): ProbeReport {
  capabilities = { ...capabilities, canvasDesynchronizedRequested: settings.desynchronized, canvasDesynchronizedReported: desyncReported };
  // Fold the live arrays into the current result set before building.
  const current = resultSets[resultSets.length - 1];
  if (current) current.timing = timing;
  lastReport = buildReport({
    url: location.href,
    readout: readoutSnapshot(),
    buttonLog: buttonLog.slice(),
    timing: {
      handlerDelayMs: timing.handlerDelayMs.slice(),
      drawDelayMs: timing.drawDelayMs.slice(),
      handlerWorkMs: timing.handlerWorkMs.slice(),
      eventHandlerDelayMs: timing.eventHandlerDelayMs.slice(),
      eventDrawDelayMs: timing.eventDrawDelayMs.slice(),
      eventHandlerWorkMs: timing.eventHandlerWorkMs.slice(),
    },
    benchmark: benchmarkResult,
    capabilities,
    recorder: {
      strokes: recorder.sessions,
      hoverSamples: recorder.hoverSamples,
    },
    settings: settingsSnapshot(),
    resultSets: resultSets.map(toReportResultSet),
  });
  return lastReport;
}

async function copyReport(): Promise<void> {
  const report = currentReport();
  // The clipboard copy leaves the samples out and says so; download for them.
  const json = reportToCopyJson(report);
  reportOutput.value = json;
  const fallbackCopy = (): boolean => {
    try {
      reportOutput.focus();
      reportOutput.select();
      // execCommand works on plain HTTP where the async clipboard API does not.
      return document.execCommand('copy');
    } catch {
      return false;
    }
  };
  try {
    if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function' && window.isSecureContext) {
      await navigator.clipboard.writeText(json);
      reportStatus.textContent = 'Report copied to clipboard (recorded samples left out; use Download recording for them).';
      return;
    }
  } catch {
    /* fall through to execCommand */
  }
  const ok = fallbackCopy();
  reportStatus.textContent = ok
    ? 'Report copied (fallback selection copy; recorded samples left out).'
    : 'Clipboard is not available here; the report is selected below — press Ctrl+C / long-press → Copy.';
}

function triggerDownload(json: string, fileName: string, status: string): void {
  reportOutput.value = json;
  try {
    const blob = new Blob([json], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = fileName;
    document.body.append(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 2000);
    facts.reportDownloaded = true;
    refreshChecklist();
    reportStatus.textContent = status;
  } catch (err) {
    reportStatus.textContent = `Download failed: ${String(err)}. The JSON is in the box below.`;
  }
}

function downloadReport(): void {
  const report = currentReport();
  triggerDownload(reportToJson(report), reportFileName(report.generatedAt), `Downloaded ${reportFileName(report.generatedAt)} (with recordings).`);
}

function downloadRecording(): void {
  const report = currentReport();
  const json = recordingToJson(report, settingsSnapshot());
  triggerDownload(json, recordingFileName(report.generatedAt), `Downloaded ${recordingFileName(report.generatedAt)} (recording only).`);
}

// ---------------------------------------------------------------------------
// Assemble page
// ---------------------------------------------------------------------------

function section(title: string, children: Array<Node | string>): HTMLElement {
  return el('section', { class: 'panel' }, [el('h2', {}, [title]), ...children]);
}

const checklistPanel = section('Checklist', [
  el('p', { class: 'note' }, ['Do these in order; items tick themselves when the page can detect them.']),
  checklistBox,
  checklistSummary,
]);

const drawingPanel = section('Pen drawing', [
  drawWrap,
  settingsGrid,
  el('h3', {}, ['Live readout']),
  readoutGrid,
  el('h3', {}, ['Button / contextmenu log']),
  logBox,
  el('h3', {}, ['Timing (inside this page — not pen-to-screen latency)']),
  timingCells,
  el('div', { class: 'buttons-row' }, [timingResetButton]),
  el('p', { class: 'note' }, [
    'event.timeStamp → handler and event.timeStamp → end of drawing, as median, p95 and maximum. ',
    'Per-event values are recorded once per pointer event (not per coalesced sample) and only while drawing; ',
    'per-sample values once per coalesced sample. ',
    'A web page cannot measure pen-to-screen latency. ',
    'To estimate real latency: film the tablet at 240 fps (slow motion) with the stylus visible; ',
    'count frames from the pen touching the glass to the ink appearing and divide by 240. ',
    'Use the same stroke for every device.',
  ]),
]);

const benchPanel = section('Tile benchmark', [
  el('p', { class: 'note' }, [
    'Run this once: press "Run tile benchmark" and wait for it to finish. ',
    'A fixed, seeded set of variable-width filled strokes is drawn into 512×512 tiles with Canvas2D, ',
    'once on the main thread and once in a worker (OffscreenCanvas), then 30 tiles are placed on screen. ',
    'Batches yield between tiles so the page stays responsive.',
  ]),
  el('div', { class: 'buttons-row' }, [benchRunButton, benchClearButton]),
  benchStatus,
  benchGrid,
  onScreenCanvas,
]);

const recorderPanel = section('Recorder', [
  el('p', { class: 'note' }, [
    'Press "Start recording", then draw strokes on the drawing area or on the recorder canvas below; ',
    'the samples (time, position in CSS pixels relative to the canvas, pressure, tilt, buttons, type) ',
    'are stored for later replay. ',
    `Every stroke stores its canvas size and devicePixelRatio; hover samples are kept but marked; `,
    'a pointercancel ends the stroke and is marked.',
  ]),
  el('div', { class: 'buttons-row' }, [recorderToggle, recorderClear]),
  recorderStatus,
  recorderArea,
]);
recorderArea.append(recorderCanvas);

const capabilityPanel = section('Capabilities', [capTable]);
capabilityPanel.append(
  el('h3', {}, ['Report']),
  reportButtons,
  reportStatus,
  reportOutput,
  el('h3', {}, ['Result sets (one per switch combination)']),
  resultSetsPanel,
);

const layout = el('div', { class: 'probe-layout' }, [
  el('div', { class: 'col' }, [checklistPanel, drawingPanel, benchPanel]),
  el('div', { class: 'col' }, [recorderPanel, capabilityPanel]),
]);

root.replaceChildren(header, warnings, layout);

// Initial canvas setup
startResultSet();
attachCanvasHandlers();
initContext();
applyPredictionCanvas();
refreshDesyncCapability();
refreshReadout();
refreshTiming();
refreshChecklist();
renderBench(null);
updateRecorderState();
refreshResultSets();

const ro = new ResizeObserver(() => {
  sizeCanvas();
  sizePredictionCanvas();
  // Resizing clears a canvas; the probe is a scratch pad, so that is fine.
});
ro.observe(probeCanvas);

const recRo = new ResizeObserver(() => sizeRecorderCanvas());
recRo.observe(recorderCanvas);

window.addEventListener('resize', () => {
  sizeCanvas();
  sizePredictionCanvas();
  sizeRecorderCanvas();
});

/** Summarize using the shared stats helper. */
function summarizeOf(values: readonly number[]) {
  return summarize(values);
}

// Expose a small hook for automated tests and manual console checking.
window.__rnoteProbe = {
  getReport: currentReport,
  reportJson: () => reportToJson(currentReport()),
  copyJson: () => reportToCopyJson(currentReport()),
  recordingJson: () => recordingToJson(currentReport(), settingsSnapshot()),
  pointerSource: activePointerSource,
  supportsRaw: POINTER_RAW_SUPPORTED,
  resetTiming: () => {
    resetTiming();
    refreshTiming();
  },
  runBenchmark: async () => {
    benchRunButton.click();
    const started = performance.now();
    while (benchRunButton.disabled && performance.now() - started < 60000) {
      await new Promise((r) => setTimeout(r, 50));
    }
    return benchmarkResult;
  },
  getBenchmark: () => benchmarkResult,
  settings,
  live,
  buttonLog,
  timing,
  resultSets,
  facts,
  recorder,
  recordingVersion: RECORDING_VERSION,
};
