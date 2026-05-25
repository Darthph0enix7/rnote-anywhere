// Save: build EngineSnapshot → JSON → gzip → Blob download.
// Matches Rnote's RnoteFile::save_as_bytes().

import pako from 'pako';
import { documentStore, reconstructImageStrokes } from '@/store/documentStore';
import { cameraStore } from '@/store/cameraStore';
import { decompress } from './decompress';
import { parse } from './parse';
import type { EngineSnapshot, Camera } from '@/types/engine';

export function saveToFile(filename?: string): void {
  const state = documentStore.getState();
  if (!state.document) throw new Error('No document to save');

  const stroke_components = reconstructImageStrokes(state.stroke_components ?? []);
  const cam = cameraStore.getState();
  const camera: Camera = {
    offset: [cam.offset.x, cam.offset.y],
    size: [cam.size.x, cam.size.y],
    zoom: cam.zoom,
  };

  const snapshot: EngineSnapshot = {
    document: state.document,
    camera,
    stroke_components,
    chrono_components: state.chrono_components ?? [],
    chrono_counter: state.chrono_counter ?? 0,
  };

  const wrapper = {
    rnotefile_wrapper: {
      version: '0.14.2',
      data: {
        engine_snapshot: snapshot,
      },
    },
  };

  const jsonString = JSON.stringify(wrapper);

  // Verify: decompress → parse the output to catch format errors early
  try {
    const compressed = pako.gzip(jsonString);
    const roundTripped = decompress(compressed);
    parse(roundTripped);
  } catch (e) {
    throw new Error(`Save verification failed (output not parseable): ${e instanceof Error ? e.message : String(e)}`);
  }

  const compressed = pako.gzip(jsonString);
  const blob = new Blob([compressed], { type: 'application/gzip' });
  const url = URL.createObjectURL(blob);

  const fname = filename || 'document.rnote';
  const a = document.createElement('a');
  a.href = url;
  a.download = fname.endsWith('.rnote') ? fname : fname + '.rnote';
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  URL.revokeObjectURL(url);
}
