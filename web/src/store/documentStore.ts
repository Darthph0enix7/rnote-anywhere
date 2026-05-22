import { createStore } from 'zustand/vanilla';
import type { Document, Camera, DocumentConfig, SlotMapEntry, StrokeData, ChronoComponent } from '@/types/engine';
import { decompress } from '@/formats/rnote/decompress';
import { parse } from '@/formats/rnote/parse';
import { cameraStore } from './cameraStore';
import { mergeAndSortStrokes } from '@/engine/strokes';
import type { MergedStroke } from '@/engine/strokes';
import { clearBitmapImageCache } from '@/renderers/BitmapImageRenderer';
import { clearVectorImageCache } from '@/renderers/VectorImageRenderer';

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

function loadSnapshot(set: (partial: Partial<DocumentState>) => void, jsonString: string) {
  const snapshot = parse(jsonString);
  set({
    document: snapshot.document,
    camera: snapshot.camera,
    loaded: true,
    error: null,
    stroke_components: snapshot.stroke_components ?? [],
    chrono_components: snapshot.chrono_components ?? [],
    chrono_counter: snapshot.chrono_counter ?? 0,
  });
  applyCamera(snapshot.camera);
  clearBitmapImageCache();
  clearVectorImageCache();
}

export function getMergedStrokes(): MergedStroke[] {
  const state = documentStore.getState();
  if (!state.stroke_components || state.stroke_components.length === 0) return [];
  return mergeAndSortStrokes(state.stroke_components, state.chrono_components);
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
      try {
        set({ error: null });
        const response = await fetch(url);
        if (!response.ok) throw new Error(`HTTP ${response.status}: ${response.statusText}`);
        const buffer = await response.arrayBuffer();
        const bytes = new Uint8Array(buffer);
        const jsonString = decompress(bytes);
        loadSnapshot(set, jsonString);
      } catch (err) {
        set({ error: err instanceof Error ? err.message : String(err), loaded: false });
      }
    },

    loadFromFile: async (file: File) => {
      try {
        set({ error: null });
        const buffer = await file.arrayBuffer();
        const bytes = new Uint8Array(buffer);
        const jsonString = decompress(bytes);
        loadSnapshot(set, jsonString);
      } catch (err) {
        set({ error: err instanceof Error ? err.message : String(err), loaded: false });
      }
    },

    loadFromBytes: (bytes: Uint8Array) => {
      try {
        const jsonString = decompress(bytes);
        loadSnapshot(set, jsonString);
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
    },

    reset: () => {
      clearBitmapImageCache();
      clearVectorImageCache();
      set({ document: null, camera: null, loaded: false, error: null, stroke_components: [], chrono_components: [], chrono_counter: 0 });
    },
  }));
}

export const documentStore = createDocumentStore();
