// Decompress .rnote gzip data to raw JSON bytes.
// Uses the pako library for client-side decompression.

import pako from 'pako';

export function decompress(compressed: Uint8Array): string {
  const inflated: Uint8Array = pako.ungzip(compressed);
  return new TextDecoder('utf-8').decode(inflated);
}