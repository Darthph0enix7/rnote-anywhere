// Parse a decompressed .rnote JSON string into typed structures.
// Validates the version and extracts the EngineSnapshot.
//
// Format history:
//   1. New flat (≥0.14):     { version, data: { engine_snapshot } }
//   2. New wrapper (≥0.14):   { rnotefile_wrapper: { version, data: { engine_snapshot } } }
//   3. Legacy wrapper (≤0.13): { rnotefile_wrapper: { version, data } }
//     (data IS the engine snapshot — no nested engine_snapshot key)

import type { EngineSnapshot } from '@/types/engine';

export function parse(jsonString: string): EngineSnapshot {
  const parsed: unknown = JSON.parse(jsonString);

  if (typeof parsed !== 'object' || parsed === null) {
    throw new Error('Invalid .rnote file — expected JSON object');
  }

  const root = parsed as Record<string, unknown>;
  let data: unknown;

  // Check if wrapped in rnotefile_wrapper
  if (typeof root.rnotefile_wrapper === 'object' && root.rnotefile_wrapper !== null) {
    const wrapper = root.rnotefile_wrapper as Record<string, unknown>;
    data = wrapper.data;
  } else {
    // Flat format: { version, data: { engine_snapshot } }
    data = root.data;
  }

  if (typeof data !== 'object' || data === null) {
    throw new Error('Invalid .rnote file — missing data');
  }

  const dataObj = data as Record<string, unknown>;

  // Check if data itself has engine_snapshot wrapper
  if (typeof dataObj.engine_snapshot === 'object' && dataObj.engine_snapshot !== null) {
    return dataObj.engine_snapshot as unknown as EngineSnapshot;
  }

  // Legacy: data IS the engine snapshot
  return dataObj as unknown as EngineSnapshot;
}
