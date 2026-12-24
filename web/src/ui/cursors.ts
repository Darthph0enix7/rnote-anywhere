// The cursors of desktop Rnote. The files in cursors/ are its icons, cut to the middle 32 pixels,
// because browsers do not show larger cursors everywhere.

const FILES = import.meta.glob<string>('./cursors/*.svg', { query: '?raw', import: 'default', eager: true });

export const CURSOR_IDS = Object.keys(FILES).map((path) => path.replace(/^.*\/|\.svg$/g, ''));

/** Value for the CSS property. The point of all cursors is in their centre. */
export function cursorValue(id: string): string {
  const svg = FILES[`./cursors/${id}.svg`];
  return svg ? `url("data:image/svg+xml,${encodeURIComponent(svg.trim())}") 16 16, crosshair` : 'crosshair';
}
