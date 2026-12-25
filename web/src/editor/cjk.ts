// Loads the fonts for Chinese, Japanese and Korean. They have several megabytes each, so this only
// happens when a text needs one. The engine decides which, see engine/crates/ink-text/src/cjk.rs.

const files = import.meta.glob<string>('../engine-pkg/fonts/NotoSansCJK*.ttf', { query: '?url', import: 'default', eager: true });

/** Addresses by file name. */
export const CJK_URLS: Record<string, string> = Object.fromEntries(
  Object.entries(files).map(([path, url]) => [path.slice(path.lastIndexOf('/') + 1), url]),
);

/** Fonts that are loaded or on their way. */
const requested = new Set<string>();
let warned = false;

/** Calls `use` when the font arrived. Does nothing if it was requested before. */
export async function loadCjkFont(file: string, use: (bytes: Uint8Array) => void): Promise<void> {
  const url = CJK_URLS[file];
  if (!url || requested.has(file)) return;
  requested.add(file);
  try {
    const response = await fetch(url);
    if (!response.ok) throw new Error(`${file}: ${response.status}`);
    use(new Uint8Array(await response.arrayBuffer()));
  } catch (error) {
    // The next text that needs it tries again
    requested.delete(file);
    if (!warned) console.warn('A font could not be loaded, so some characters are shown as boxes.', error);
    warned = true;
  }
}
