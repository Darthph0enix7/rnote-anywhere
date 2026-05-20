import { createStore } from 'zustand/vanilla';
import type { Document, Camera, DocumentConfig } from '@/types/engine';
import { decompress } from '@/formats/rnote/decompress';
import { parse } from '@/formats/rnote/parse';

export interface DocumentState {
  document: Document | null;
  camera: Camera | null;
  loaded: boolean;
  error: string | null;
}

export interface DocumentActions {
  loadFromUrl: (url: string) => Promise<void>;
  loadFromFile: (file: File) => Promise<void>;
  loadFromBytes: (bytes: Uint8Array) => void;
  setDocument: (doc: Document) => void;
  setCamera: (cam: Camera) => void;
  updateConfig: (partial: Partial<DocumentConfig>) => void;
  addPage: () => void;
  removePage: () => void;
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

export function createDocumentStore() {
  return createStore<DocumentState & DocumentActions>((set) => ({
    document: null,
    camera: null,
    loaded: false,
    error: null,

    loadFromUrl: async (url: string) => {
      try {
        set({ error: null });
        const response = await fetch(url);
        if (!response.ok) throw new Error(`HTTP ${response.status}: ${response.statusText}`);
        const buffer = await response.arrayBuffer();
        const bytes = new Uint8Array(buffer);
        set({ error: null });
        const jsonString = decompress(bytes);
        const snapshot = parse(jsonString);
        set({
          document: snapshot.document,
          camera: snapshot.camera,
          loaded: true,
          error: null,
        });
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
        const snapshot = parse(jsonString);
        set({
          document: snapshot.document,
          camera: snapshot.camera,
          loaded: true,
          error: null,
        });
      } catch (err) {
        set({ error: err instanceof Error ? err.message : String(err), loaded: false });
      }
    },

    loadFromBytes: (bytes: Uint8Array) => {
      try {
        const jsonString = decompress(bytes);
        const snapshot = parse(jsonString);
        set({
          document: snapshot.document,
          camera: snapshot.camera,
          loaded: true,
          error: null,
        });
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
      // If format changed, recompute document width/height from format
      let newWidth = state.document.width;
      let newHeight = state.document.height;
      if (partial.format) {
        const fmt = partial.format;
        newWidth = fmt.width ?? newWidth;
        newHeight = fmt.height ?? newHeight;
      }
      set({
        document: {
          ...state.document,
          config: newConfig,
          width: newWidth,
          height: newHeight,
        },
      });
    },
    addPage: () => {
      const state = documentStore.getState();
      if (!state.document) return;
      const fmtHeight = state.document.config.format.height;
      documentStore.getState().setDocument({
        ...state.document,
        height: state.document.height + fmtHeight,
      });
    },

    removePage: () => {
      const state = documentStore.getState();
      if (!state.document) return;
      const fmtHeight = state.document.config.format.height;
      const minHeight = fmtHeight;
      if (state.document.height <= minHeight) return;
      documentStore.getState().setDocument({
        ...state.document,
        height: Math.max(minHeight, state.document.height - fmtHeight),
      });
    },

    reset: () => set({ document: null, camera: null, loaded: false, error: null }),
  }));
}

export const documentStore = createDocumentStore();