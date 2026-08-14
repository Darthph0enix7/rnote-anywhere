import { createStore } from 'zustand/vanilla';
import type { Document, Camera, DocumentConfig, SlotMapEntry, StrokeData, ChronoComponent } from '@/types/engine';
import { decompress } from '@/formats/rnote/decompress';
import { parse } from '@/formats/rnote/parse';
import { cameraStore } from './cameraStore';
import { mergeAndSortStrokes } from '@/engine/strokes';
import type { MergedStroke } from '@/engine/strokes';
import { clearBitmapImageCache } from '@/renderers/BitmapImageRenderer';
import { clearVectorImageCache } from '@/renderers/VectorImageRenderer';
import { translateStroke, scaleStroke, rotateStroke } from '@/engine/transform';
import { historyStore } from './historyStore';
import { trashCollidingStrokes, splitCollidingStrokes } from '@/engine/eraser';
import type { EraserStyle } from './eraserStore';
import type { Aabb } from '@/utils/geometry';
import { imageStore, type ImageRef } from './imageStore';

export interface DocumentState {
  document: Document | null;
  camera: Camera | null;
  loaded: boolean;
  error: string | null;
  stroke_components: SlotMapEntry<StrokeData>[];
  chrono_components: SlotMapEntry<ChronoComponent>[];
  chrono_counter: number;
}

export interface DocumentActions {
  loadFromUrl: (url: string) => Promise<void>;
  loadFromFile: (file: File) => Promise<void>;
  loadFromBytes: (bytes: Uint8Array) => void;
  setDocument: (doc: Document) => void;
  setCamera: (cam: Camera) => void;
  updateConfig: (partial: Partial<DocumentConfig>) => void;
  setRows: (rows: number) => void;
  setCols: (cols: number) => void;
  translateStrokes: (keys: number[], dx: number, dy: number) => boolean;
  scaleStrokes: (keys: number[], sx: number, sy: number, pivotX: number, pivotY: number) => boolean;
  rotateStrokes: (keys: number[], angle: number, cx: number, cy: number) => boolean;
  removeStrokes: (keys: number[]) => boolean;
  applyEraser: (eraserBounds: Aabb, style: EraserStyle, viewport?: Aabb) => boolean;
  insertStroke: (data: StrokeData, layer: import('@/types/rnote').StrokeLayer) => number;
  extendStroke: (key: number, segments: import('@/types/rnote').Segment[]) => void;
  undo: () => void;
  redo: () => void;
  recordHistory: () => void;
  reset: () => void;
}

export type DocumentStore = ReturnType<typeof createDocumentStore>;

export const defaultDocument: Document = {
  config: {
    format: {
      width: 1123,
      height: 1587,
      dpi: 96,
      orientation: 'portrait',
      border_color: { r: 0.871, g: 0.867, b: 0.855, a: 1 },
      show_borders: true,
      show_origin_indicator: true,
    },
    background: {
      color: { r: 1, g: 1, b: 1, a: 1 },
      pattern: 'dots',
      pattern_size: [32, 32],
      pattern_color: { r: 0.8, g: 0.9, b: 1, a: 1 },
      pattern_width: 1,
    },
    layout: 'infinite',
  },
  x: 0,
  y: 0,
  width: 1123,
  height: 1587,
};

export const defaultCamera: Camera = {
  offset: [-96, -96],
  size: [800, 600],
  zoom: 1.0,
};

function applyCamera(cam: Camera) {
  cameraStore.setState({
    offset: { x: cam.offset[0], y: cam.offset[1] },
    zoom: cam.zoom,
  });
}

function computeDocBounds(layout: string, rows: number, cols: number, fw: number, fh: number): Pick<Document, 'x' | 'y' | 'width' | 'height'> {
  const r = Math.max(1, Math.round(rows));
  const c = Math.max(1, Math.round(cols));

  if (layout === 'fixed_size' || layout === 'continuous_vertical') {
    return { x: 0, y: 0, width: fw, height: r * fh };
  } else if (layout === 'semi_infinite') {
    return { x: 0, y: 0, width: c * fw, height: r * fh };
  } else {
    // infinite: center the grid on the origin
    const xOffset = -Math.floor(c / 2) * fw;
    const yOffset = -Math.floor(r / 2) * fh;
    return { x: xOffset, y: yOffset, width: c * fw, height: r * fh };
  }
}

export function rowsFromDoc(doc: Document): number {
  const fh = doc.config.format.height;
  if (fh <= 0) return 1;
  return Math.max(1, Math.round(doc.height / fh));
}

export function colsFromDoc(doc: Document): number {
  const fw = doc.config.format.width;
  if (fw <= 0) return 1;
  return Math.max(1, Math.round(doc.width / fw));
}

function extractImages(comps: SlotMapEntry<StrokeData>[]): SlotMapEntry<StrokeData>[] {
  return comps.map(slot => {
    if (!slot.value) return slot;
    const val = slot.value as Record<string, unknown>;

    if (val.bitmapimage) {
      const bi = val.bitmapimage as Record<string, unknown>;
      const img = bi.image as Record<string, unknown> | undefined;
      if (img?.base64_data) {
        const ref: ImageRef = imageStore.storeBitmap({
          base64_data: img.base64_data as string,
          pixel_width: (img.pixel_width as number) ?? 0,
          pixel_height: (img.pixel_height as number) ?? 0,
        });
        const stripped: Record<string, unknown> = { ...bi, _imgRef: ref };
        delete stripped.image;
        return { ...slot, value: { bitmapimage: stripped } as unknown as StrokeData };
      }
    }

    if (val.vectorimage) {
      const vi = val.vectorimage as Record<string, unknown>;
      if (vi.svg_data) {
        const ref: ImageRef = imageStore.storeVector({
          svg_data: vi.svg_data as string,
          intrinsic_size: (vi.intrinsic_size as [number, number]) ?? [0, 0],
        });
        const stripped: Record<string, unknown> = { ...vi, _imgRef: ref };
        delete stripped.svg_data;
        delete stripped.intrinsic_size;
        return { ...slot, value: { vectorimage: stripped } as unknown as StrokeData };
      }
    }

    return slot;
  });
}

export function reconstructImageStrokes(comps: SlotMapEntry<StrokeData>[]): SlotMapEntry<StrokeData>[] {
  return comps.map(slot => {
    if (!slot.value) return slot;
    const val = slot.value as Record<string, unknown>;

    if (val.bitmapimage) {
      const bi = val.bitmapimage as Record<string, unknown>;
      const ref = bi._imgRef as string | undefined;
      if (ref) {
        const img = imageStore.getBitmap(ref);
        if (img) {
          const restored: Record<string, unknown> = { ...bi, image: { base64_data: img.base64_data, pixel_width: img.pixel_width, pixel_height: img.pixel_height } };
          delete restored._imgRef;
          return { ...slot, value: { bitmapimage: restored } as unknown as StrokeData };
        }
      }
    }

    if (val.vectorimage) {
      const vi = val.vectorimage as Record<string, unknown>;
      const ref = vi._imgRef as string | undefined;
      if (ref) {
        const img = imageStore.getVector(ref);
        if (img) {
          const restored: Record<string, unknown> = { ...vi, svg_data: img.svg_data, intrinsic_size: img.intrinsic_size };
          delete restored._imgRef;
          return { ...slot, value: { vectorimage: restored } as unknown as StrokeData };
        }
      }
    }

    return slot;
  });
}

function loadSnapshot(set: (partial: Partial<DocumentState>) => void, jsonString: string) {
  const snapshot = parse(jsonString);

  // Extract image data from strokes into shared store to reduce memory
  imageStore.clear();
  const comps = extractImages(snapshot.stroke_components ?? []);

  set({
    document: snapshot.document,
    camera: snapshot.camera,
    loaded: true,
    error: null,
    stroke_components: comps,
    chrono_components: snapshot.chrono_components ?? [],
    chrono_counter: snapshot.chrono_counter ?? 0,
  });
  applyCamera(snapshot.camera);
  clearBitmapImageCache();
  clearVectorImageCache();
  const state = documentStore.getState();
  queueMicrotask(() => {
    historyStore.getState().record(state.stroke_components, state.chrono_components, state.chrono_counter);
  });
}

function recordHistoryBeforeMutation() {
  const state = documentStore.getState();
  if (state.stroke_components.length > 0) {
    historyStore.getState().record(state.stroke_components, state.chrono_components, state.chrono_counter);
  }
}

export function restoreFromHistory(entry: { stroke_components: SlotMapEntry<StrokeData>[]; chrono_components: SlotMapEntry<ChronoComponent>[]; chrono_counter: number }) {
  documentStore.setState({
    stroke_components: entry.stroke_components,
    chrono_components: entry.chrono_components,
    chrono_counter: entry.chrono_counter,
  });
  cachedMerged = null;
  cachedComponentsRef = null;
  cachedChronoRef = null;
}

let cachedMerged: MergedStroke[] | null = null;
let cachedComponentsRef: unknown = null;
let cachedChronoRef: unknown = null;

export function getMergedStrokes(): MergedStroke[] {
  const state = documentStore.getState();
  // Fast identity check: if the array references haven't changed, return cached
  if (
    cachedComponentsRef === state.stroke_components &&
    cachedChronoRef === state.chrono_components &&
    cachedMerged
  ) {
    return cachedMerged;
  }
  if (!state.stroke_components || state.stroke_components.length === 0) {
    cachedMerged = [];
    cachedComponentsRef = state.stroke_components;
    cachedChronoRef = state.chrono_components;
    return [];
  }
  cachedMerged = mergeAndSortStrokes(state.stroke_components, state.chrono_components);
  cachedComponentsRef = state.stroke_components;
  cachedChronoRef = state.chrono_components;
  return cachedMerged;
}

export function createDocumentStore() {
  return createStore<DocumentState & DocumentActions>((set) => ({
    document: null,
    camera: null,
    loaded: false,
    error: null,
    stroke_components: [],
    chrono_components: [],
    chrono_counter: 0,

    loadFromUrl: async (url: string) => {
      set({ error: null, loaded: false });
      try {
        const response = await fetch(url);
        if (!response.ok) throw new Error(`HTTP ${response.status}: ${response.statusText}`);
        const buffer = await response.arrayBuffer();
        const bytes = new Uint8Array(buffer);
        const jsonString = decompress(bytes);
        loadSnapshot(set, jsonString);
        cachedMerged = null;
        cachedComponentsRef = null;
        cachedChronoRef = null;
      } catch (err) {
        set({ error: err instanceof Error ? err.message : String(err), loaded: false });
      }
    },

    loadFromFile: async (file: File) => {
      set({ error: null, loaded: false });
      try {
        const buffer = await file.arrayBuffer();
        const bytes = new Uint8Array(buffer);
        const jsonString = decompress(bytes);
        loadSnapshot(set, jsonString);
        cachedMerged = null;
        cachedComponentsRef = null;
        cachedChronoRef = null;
      } catch (err) {
        set({ error: err instanceof Error ? err.message : String(err), loaded: false });
      }
    },

    loadFromBytes: (bytes: Uint8Array) => {
      set({ error: null, loaded: false });
      try {
        const jsonString = decompress(bytes);
        loadSnapshot(set, jsonString);
        cachedMerged = null;
        cachedComponentsRef = null;
        cachedChronoRef = null;
      } catch (err) {
        set({ error: err instanceof Error ? err.message : String(err), loaded: false });
      }
    },

    setDocument: (doc: Document) => set({ document: doc }),
    setCamera: (cam: Camera) => set({ camera: cam }),

    updateConfig: (partial: Partial<DocumentConfig>) => {
      const state = documentStore.getState();
      if (!state.document) return;
      const oldConfig = state.document.config;
      const newConfig = { ...oldConfig, ...partial };

      // Recompute doc bounds if layout or format changed
      let newBounds: Pick<Document, 'x' | 'y' | 'width' | 'height'> | undefined;
      if (partial.layout || partial.format) {
        const r = rowsFromDoc(state.document);
        const c = colsFromDoc(state.document);
        newBounds = computeDocBounds(
          newConfig.layout,
          r,
          c,
          newConfig.format.width,
          newConfig.format.height,
        );
      }

      set({
        document: {
          ...state.document,
          config: newConfig,
          ...(newBounds ?? {}),
        },
      });
      cachedMerged = null;
      cachedComponentsRef = null;
      cachedChronoRef = null;
    },

    setRows: (rows: number) => {
      const state = documentStore.getState();
      if (!state.document) return;
      const r = Math.max(1, Math.round(rows));
      const c = colsFromDoc(state.document);
      const layout = state.document.config.layout;
      const fw = state.document.config.format.width;
      const fh = state.document.config.format.height;
      const bounds = computeDocBounds(layout, r, c, fw, fh);
      set({
        document: {
          ...state.document,
          ...bounds,
        },
      });
      cachedMerged = null;
      cachedComponentsRef = null;
      cachedChronoRef = null;
    },

    setCols: (cols: number) => {
      const state = documentStore.getState();
      if (!state.document) return;
      const r = rowsFromDoc(state.document);
      const c = Math.max(1, Math.round(cols));
      const layout = state.document.config.layout;
      const fw = state.document.config.format.width;
      const fh = state.document.config.format.height;
      const bounds = computeDocBounds(layout, r, c, fw, fh);
      set({
        document: {
          ...state.document,
          ...bounds,
        },
      });
      cachedMerged = null;
      cachedComponentsRef = null;
      cachedChronoRef = null;
    },

    translateStrokes: (keys: number[], dx: number, dy: number) => {
      const state = documentStore.getState();
      const comps = state.stroke_components ? [...state.stroke_components] : [];
      const keySet = new Set(keys);
      let applied = false;
      for (let i = 0; i < comps.length; i++) {
        if (keySet.has(i) && comps[i].value) {
          translateStroke(comps[i].value!, dx, dy);
          applied = true;
        }
      }
      if (!applied) return false;
      set({ stroke_components: comps });
      cachedMerged = null;
      cachedComponentsRef = null;
      cachedChronoRef = null;
      return true;
    },

    scaleStrokes: (keys: number[], sx: number, sy: number, pivotX: number, pivotY: number) => {
      const state = documentStore.getState();
      const comps = state.stroke_components ? [...state.stroke_components] : [];
      const keySet = new Set(keys);
      let applied = false;
      for (let i = 0; i < comps.length; i++) {
        if (keySet.has(i) && comps[i].value) {
          scaleStroke(comps[i].value!, sx, sy, pivotX, pivotY);
          applied = true;
        }
      }
      if (!applied) return false;
      set({ stroke_components: comps });
      cachedMerged = null;
      cachedComponentsRef = null;
      cachedChronoRef = null;
      return true;
    },

    rotateStrokes: (keys: number[], angle: number, cx: number, cy: number) => {
      const state = documentStore.getState();
      const comps = state.stroke_components ? [...state.stroke_components] : [];
      const keySet = new Set(keys);
      let applied = false;
      for (let i = 0; i < comps.length; i++) {
        if (keySet.has(i) && comps[i].value) {
          rotateStroke(comps[i].value!, angle, cx, cy);
          applied = true;
        }
      }
      if (!applied) return false;
      set({ stroke_components: comps });
      cachedMerged = null;
      cachedComponentsRef = null;
      cachedChronoRef = null;
      return true;
    },

    removeStrokes: (keys: number[]) => {
      const state = documentStore.getState();
      const comps = state.stroke_components ? [...state.stroke_components] : [];
      const keySet = new Set(keys);
      let applied = false;
      for (let i = 0; i < comps.length; i++) {
        if (keySet.has(i) && comps[i].value) {
          comps[i] = { ...comps[i], value: null };
          applied = true;
        }
      }
      if (!applied) return false;
      set({ stroke_components: comps });
      cachedMerged = null;
      cachedComponentsRef = null;
      cachedChronoRef = null;
      return true;
    },

    applyEraser: (eraserBounds: Aabb, style: EraserStyle, viewport?: Aabb) => {
      const state = documentStore.getState();
      if (style === 'trash_colliding_strokes') {
        const newComps = trashCollidingStrokes(eraserBounds, state.stroke_components, viewport);
        if (newComps === state.stroke_components) return false;
        set({ stroke_components: newComps });
      } else {
        const result = splitCollidingStrokes(
          eraserBounds,
          state.stroke_components,
          state.chrono_components,
          state.chrono_counter,
          viewport,
        );
        if (result.stroke_components === state.stroke_components && result.chrono_components === state.chrono_components) return false;
        set({
          stroke_components: result.stroke_components,
          chrono_components: result.chrono_components,
          chrono_counter: result.chrono_counter,
        });
      }
      cachedMerged = null;
      cachedComponentsRef = null;
      cachedChronoRef = null;
      return true;
    },

    insertStroke: (data: StrokeData, layer: import('@/types/rnote').StrokeLayer): number => {
      const state = documentStore.getState();
      const comps = [...state.stroke_components];
      const chronos = [...state.chrono_components];
      const counter = state.chrono_counter + 1;
      const idx = comps.length;
      comps.push({ value: data, version: 0 });
      chronos.push({ value: { t: counter, layer }, version: 0 });
      set({ stroke_components: comps, chrono_components: chronos, chrono_counter: counter });
      cachedMerged = null;
      cachedComponentsRef = null;
      cachedChronoRef = null;
      return idx;
    },

    extendStroke: (key: number, segments: import('@/types/rnote').Segment[]) => {
      const state = documentStore.getState();
      const comps = [...state.stroke_components];
      const slot = comps[key];
      if (!slot?.value?.brushstroke) return;
      const bs = slot.value.brushstroke as Record<string, unknown>;
      const path = bs.path as import('@/types/rnote').PenPath;
      if (!path) return;
      path.segments.push(...segments);
      set({ stroke_components: comps });
      cachedMerged = null;
      cachedComponentsRef = null;
      cachedChronoRef = null;
    },

    undo: () => {
      const entry = historyStore.getState().undo();
      if (entry) restoreFromHistory(entry);
    },

    redo: () => {
      const entry = historyStore.getState().redo();
      if (entry) restoreFromHistory(entry);
    },

    recordHistory: () => {
      recordHistoryBeforeMutation();
    },

    reset: () => {
      clearBitmapImageCache();
      clearVectorImageCache();
      imageStore.clear();
      set({ document: null, camera: null, loaded: false, error: null, stroke_components: [], chrono_components: [], chrono_counter: 0 });
      cachedMerged = null;
      cachedComponentsRef = null;
      cachedChronoRef = null;
    },
  }));
}

export const documentStore = createDocumentStore();
