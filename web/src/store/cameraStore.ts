import { createStore } from 'zustand/vanilla';
import type { Document } from '@/types/engine';
import { clampOffset, clampZoom, zoomCenter, ZOOM_DEFAULT, OVERSHOOT } from '@/engine/camera';
import type { Vec2 } from '@/utils/geometry';

export interface CameraState {
  offset: Vec2;
  size: Vec2;
  zoom: number;
}

export interface CameraActions {
  panBy: (delta: Vec2, doc: Document) => void;
  zoomTo: (newZoom: number, center: Vec2, doc: Document) => void;
  resizeTo: (width: number, height: number) => void;
  centerOnDocument: (doc: Document) => void;
  reset: () => void;
}

export type CameraStore = ReturnType<typeof createCameraStore>;

const initialState: CameraState = {
  offset: { x: -OVERSHOOT, y: -OVERSHOOT },
  size: { x: 800, y: 600 },
  zoom: ZOOM_DEFAULT,
};

export function createCameraStore() {
  return createStore<CameraState & CameraActions>((set, get) => ({
    ...initialState,

    panBy: (delta: Vec2, doc: Document) => {
      const state = get();
      const camera = {
        offset: [state.offset.x, state.offset.y] as [number, number],
        size: [state.size.x, state.size.y] as [number, number],
        zoom: state.zoom,
      };
      const newOffset = clampOffset(
        { x: state.offset.x + delta.x, y: state.offset.y + delta.y },
        camera,
        doc,
      );
      set({ offset: newOffset });
    },

    zoomTo: (newZoom: number, cursor: Vec2, doc: Document) => {
      const state = get();
      const clamped = clampZoom(newZoom);
      const oldZoom = state.zoom;
      const scale = clamped / oldZoom;

      const center = zoomCenter(cursor, { offset: [state.offset.x, state.offset.y], size: [state.size.x, state.size.y], zoom: state.zoom }, doc);

      const camera = {
        offset: [state.offset.x, state.offset.y] as [number, number],
        size: [state.size.x, state.size.y] as [number, number],
        zoom: state.zoom,
      };

      const newOffset = clampOffset(
        {
          x: state.offset.x * scale + center.x * (scale - 1),
          y: state.offset.y * scale + center.y * (scale - 1),
        },
        { ...camera, zoom: clamped },
        doc,
      );
      set({ zoom: clamped, offset: newOffset });
    },

    resizeTo: (width: number, height: number) => {
      set({ size: { x: width, y: height } });
    },

    centerOnDocument: (doc: Document) => {
      const state = get();
      const docCenterX = doc.x + doc.width / 2;
      const docCenterY = doc.y + doc.height / 2;
      set({
        offset: {
          x: docCenterX * state.zoom - state.size.x / 2,
          y: docCenterY * state.zoom - state.size.y / 2,
        },
      });
    },

    reset: () => set(initialState),
  }));
}

export const cameraStore = createCameraStore();