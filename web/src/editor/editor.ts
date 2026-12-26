// Connects engine, renderer and input. The user interface only talks to this class.

import init, { cjk_files_for, WebEngine } from '../engine-pkg/ink_web';
import wasmUrl from '../engine-pkg/ink_web_bg.wasm?url';
import type { Color, DocumentConfig } from './background';
import { CJK_URLS, loadCjkFont } from './cjk';
import type { BrushConfig, EngineConfig, EraserConfig, PenStyle, ShortcutKey, TextAlignment, TextAttribute } from './config';
import { readDocument, writeDocument, type ReadDocument } from './document-client';
import { putParts, takeParts } from './document-worker';
import { PointerInput, type InputTarget, type PenButton } from './input';
import { Recovery, type UnsavedDocument } from './recovery';
import { Renderer } from './renderer';
import { penSounds } from './sounds';
import type { Transfer } from './transfer';
import { TransferClient } from './transfer-client';
import { IS_MAC, modifierBits, TextInput, textKey, type TextTarget } from './textinput';

export type * from './config';
export * from './transfer';
export { readDocument, type ReadDocument };

/** Bits returned by the engine. The numbers must match engine/crates/ink-web/src/lib.rs. */
const VIEW = 2;
const MODIFIED = 4;
const HANDLED = 32;

/** Strokes in the clipboard, the same format and name as in desktop Rnote. */
const STROKES_MIME = 'application/rnote-stroke-content';
const BLINK_MS = 800;
/** Clicks within this time and distance count as a double or triple click. */
const MULTI_CLICK_MS = 400;
const MULTI_CLICK_PX = 6;

const TEXT_SHORTCUTS: Record<string, TextAttribute> = {
  b: { font_weight: 700 },
  i: { font_style: 'italic' },
  u: { underline: true },
};

// The glob keys keep the original file names; the URLs are hashed in a production build, so
// filter the keys, not the URLs.
const FONT_FILES = import.meta.glob<string>('../engine-pkg/fonts/*.ttf', { query: '?url', import: 'default', eager: true });
/** All but the large ones in cjk.ts, which are only loaded when a text needs them. */
const SMALL_FONT_URLS = Object.entries(FONT_FILES)
  .filter(([path]) => !/\/NotoSansCJK[A-Za-z]+-Regular\.ttf$/.test(path))
  .map(([, url]) => url);

/** Fonts belong to all documents, so they are loaded once and shared. */
let bundledFonts: Promise<void> | null = null;
/** Fonts added with addFont. */
const extraFonts: Uint8Array[] = [];
const editors = new Set<Editor>();
/** The strokes copied last in this window. */
let copiedStrokes: string | null = null;

async function loadBundledFonts(): Promise<void> {
  const files = await Promise.allSettled(
    SMALL_FONT_URLS.map(async (url) => {
      const response = await fetch(url);
      if (!response.ok) throw new Error(`${url}: ${response.status}`);
      return new Uint8Array(await response.arrayBuffer());
    }),
  );
  // Not the engine of an open note, because that can be closed meanwhile
  const engine = new WebEngine();
  for (const file of files) {
    if (file.status === 'fulfilled') engine.add_font(file.value);
    else console.warn('A font could not be loaded.', file.reason);
  }
  engine.free();
}

/** A document as a file, on its way to storage. */
export interface PendingSave {
  bytes: Uint8Array;
  /**
   * To be called once the bytes are stored safely. Changes made in the meantime stay unsaved, and
   * the recovery copy is kept for them.
   */
  markSaved(): void;
}

export interface EditorState {
  /** The pen in use, including one that is only active while a button is held. */
  tool: PenStyle;
  /** Whether typed text ends up on the page. */
  typing: boolean;
  /** Number of selected strokes. */
  selected: number;
  touchDrawing: boolean;
  canUndo: boolean;
  canRedo: boolean;
  zoom: number;
  /** Changed since the last save or load. */
  modified: boolean;
}

/** Zooming counts as finished after this time without a change. */
const ZOOM_SETTLE_MS = 150;
/** A recovery copy is written this long after the last change, but at the latest after the second time. */
const RECOVERY_IDLE_MS = 1500;
const RECOVERY_MAX_MS = 10000;
/** The canvases get their exact size when the view kept its size for this long. */
const TRIM_MS = 250;

export class Editor implements InputTarget, TextTarget {
  private readonly renderer: Renderer;
  private readonly input: PointerInput;
  private readonly textInput: TextInput;
  private blinkTimer: ReturnType<typeof setInterval> | undefined;
  private lastClick = { time: -Infinity, x: 0, y: 0, count: 0 };
  /** Resolves when texts are shown in their real fonts. */
  readonly fontsLoaded: Promise<void>;
  /** Import and export. */
  readonly transfer: Transfer;
  private readonly observer: ResizeObserver;
  private readonly listeners = new Set<(state: EditorState) => void>();
  private zoomTimer: ReturnType<typeof setTimeout> | undefined;
  private modified = false;
  /** Counts changes, to notice those made while a file is being written. */
  private revision = 0;
  private exportedRevision = -1;
  private notifyQueued = false;
  private readonly viewListeners = new Set<() => void>();
  /** The last visible part that was reported, so that the scrollbars are only told about changes. */
  private viewKey = '';
  private readonly themeObserver: MutationObserver;
  private disposed = false;
  /** Whether this is the note the user works on. Others ignore the keyboard and the clipboard. */
  private active = true;
  /** The view changed its size while the note was hidden. */
  private sizeStale = false;
  private sized = false;
  private trimTimer: ReturnType<typeof setTimeout> | undefined;

  static async create(host: HTMLElement): Promise<Editor> {
    // Both before the editor exists, because it accepts strokes from then on. Otherwise the first
    // ones would have no recovery copy.
    const [recovery] = await Promise.all([Recovery.open(), init({ module_or_path: wasmUrl })]);
    const editor = new Editor(host, new WebEngine());
    editor.recovery = recovery;
    return editor;
  }

  private constructor(
    private readonly host: HTMLElement,
    private readonly engine: WebEngine,
  ) {
    this.renderer = new Renderer(engine);
    for (const canvas of [this.renderer.page, this.renderer.live, this.renderer.over, this.renderer.overlay]) {
      canvas.style.position = 'absolute';
      canvas.style.inset = '0';
      host.append(canvas);
    }
    this.renderer.live.style.pointerEvents = 'none';
    this.renderer.over.style.pointerEvents = 'none';
    this.renderer.overlay.style.pointerEvents = 'none';
    this.input = new PointerInput(host, this);
    this.textInput = new TextInput(host, this);
    document.addEventListener('copy', this.onCopy);
    document.addEventListener('cut', this.onCopy);
    document.addEventListener('paste', this.onPaste);
    this.fontsLoaded = this.loadFonts();
    this.transfer = new TransferClient({
      engine,
      fontUrls: SMALL_FONT_URLS,
      cjkUrls: CJK_URLS,
      extraFonts,
      toDocument: (x, y) => {
        const [ox, oy, zoom] = engine.view() as unknown as [number, number, number];
        return [(ox + x) / zoom, (oy + y) / zoom];
      },
      apply: (bits) => this.apply(bits),
      replaceDocument: (bytes) => {
        this.load(bytes);
        this.documentChanged();
      },
    });
    this.observer = new ResizeObserver(() => this.resize());
    this.observer.observe(host);
    this.renderer.updateTheme();
    this.themeObserver = new MutationObserver(() => this.renderer.updateTheme());
    this.themeObserver.observe(document.documentElement, { attributeFilter: ['data-theme'] });
    editors.add(this);
    document.addEventListener('visibilitychange', this.onHidden);
    this.resize();
  }

  /** Close the note. An unsaved one keeps its recovery copy, unless discardChanges was called. */
  dispose(): void {
    if (this.disposed) return;
    this.disposed = true;
    editors.delete(this);
    clearTimeout(this.zoomTimer);
    clearTimeout(this.trimTimer);
    clearTimeout(this.recoveryTimer);
    document.removeEventListener('visibilitychange', this.onHidden);
    clearInterval(this.blinkTimer);
    document.removeEventListener('copy', this.onCopy);
    document.removeEventListener('cut', this.onCopy);
    document.removeEventListener('paste', this.onPaste);
    this.input.dispose();
    this.observer.disconnect();
    this.themeObserver.disconnect();
    this.renderer.dispose();
    this.listeners.clear();
    // The copy of a saved note may still be on its way out
    void this.recoveryWork.finally(() => this.recovery?.close());
    this.engine.free();
  }

  /** Only one of several open notes may be active. */
  setActive(active: boolean): void {
    if (this.active === active) return;
    this.active = active;
    this.input.reset();
    this.syncText();
    if (active && this.sizeStale) this.fit(false);
    else if (active) this.renderer.update();
  }

  private resize(): void {
    // Hidden notes would make every step of an animation slower
    if (this.active) this.fit(false);
    else this.sizeStale = true;
  }

  /** Adapt to the size of the view. Drawn at once, because a resized canvas is black until then. */
  private fit(exact: boolean): void {
    clearTimeout(this.trimTimer);
    this.sizeStale = false;
    const { width, height } = this.host.getBoundingClientRect();
    const dpr = window.devicePixelRatio || 1;
    this.engine.set_view_size(width, height, dpr);
    this.renderer.resize(width, height, dpr, exact || !this.sized);
    this.sized = true;
    this.renderer.update();
    this.renderer.drawNow();
    if (this.renderer.oversized) this.trimTimer = setTimeout(() => this.trim(), TRIM_MS);
    this.viewChanged();
  }

  private trim(): void {
    if (this.disposed) return;
    // It would clear the stroke that is being drawn
    if (this.penIsDown) this.trimTimer = setTimeout(() => this.trim(), TRIM_MS);
    else this.fit(true);
  }

  // State for the user interface

  subscribe(listener: (state: EditorState) => void): () => void {
    this.listeners.add(listener);
    listener(this.state);
    return () => this.listeners.delete(listener);
  }

  get state(): EditorState {
    return {
      tool: this.engine.pen_style() as PenStyle,
      typing: this.engine.accepts_text(),
      selected: this.engine.selection_len(),
      touchDrawing: this.input.options.touchDrawing,
      canUndo: this.engine.can_undo(),
      canRedo: this.engine.can_redo(),
      zoom: this.engine.view()[2]!,
      modified: this.modified,
    };
  }

  /** At most once per frame, so that it never slows down input. */
  private notify(): void {
    if (this.notifyQueued) return;
    this.notifyQueued = true;
    requestAnimationFrame(() => {
      this.notifyQueued = false;
      if (this.disposed) return;
      const state = this.state;
      for (const listener of this.listeners) listener(state);
    });
  }

  private documentChanged(): void {
    this.modified = true;
    this.revision++;
    this.scheduleRecovery();
    this.notify();
  }

  /** Whether everything visible is drawn. For tests. */
  get idle(): boolean {
    return this.renderer.idle;
  }

  /** Called before any drawing input is handled. For the interface to close menus and panels. */
  onPointerDown(listener: (e: PointerEvent) => void): () => void {
    return this.input.onPointerDown(listener);
  }

  /** A small picture of what the note shows, not larger than the given size in pixels. */
  thumbnail(maxWidth: number, maxHeight: number): HTMLCanvasElement {
    if (this.sizeStale || (this.renderer.oversized && !this.penIsDown)) this.fit(true);
    return this.renderer.thumbnail(maxWidth, maxHeight);
  }

  /** Whether bounds, hitboxes, positions and statistics are shown. */
  get visualDebug(): boolean {
    return this.renderer.debug;
  }

  set visualDebug(on: boolean) {
    this.renderer.debug = on;
    this.renderer.requestOverlay();
  }

  /** The latest pen events as text, for finding problems with a tablet. */
  get inputLog(): string {
    return this.input.logText;
  }

  /** Animates to a new zoom level around a point of the view. */
  zoomSmoothly(zoom: number, x?: number, y?: number): void {
    const cx = x ?? this.host.clientWidth / 2;
    const cy = y ?? this.host.clientHeight / 2;
    const start = this.engine.view()[2]!;
    const from = performance.now();
    const animate = () => {
      const t = Math.min(1, (performance.now() - from) / 180);
      const ease = 1 - Math.pow(1 - t, 3);
      this.zoomTo(start * Math.pow(zoom / start, ease), cx, cy);
      if (t < 1) requestAnimationFrame(animate);
    };
    animate();
  }


  // Files

  /** Throws if the file can not be read. The current document then stays open. */
  load(bytes: Uint8Array): void {
    this.input.reset();
    this.engine.load(bytes);
    this.loaded();
  }

  /** Show a document that was read with readDocument. If this throws, the old one stays open. */
  open(document: ReadDocument): void {
    if ('whole' in document) return this.load(document.whole);
    this.input.reset();
    putParts(this.engine, document.parts);
    this.loaded();
  }

  /** The document as it is now. Only a small part of the work blocks the page. */
  async prepareSave(): Promise<PendingSave> {
    const { revision } = this;
    const parts = takeParts(this.engine);
    let bytes = parts && (await writeDocument(parts));
    if (!bytes) {
      if (this.disposed) throw new Error('The note is closed.');
      if (this.revision !== revision) return this.prepareSave();
      bytes = this.engine.save();
    }
    return {
      bytes,
      markSaved: () => {
        if (!this.disposed && this.revision === revision) this.saved();
      },
    };
  }

  /** Count the note as changed, for example because its file is gone. */
  touch(): void {
    this.documentChanged();
  }

  /** Whether a stroke or another movement is in progress. */
  get busy(): boolean {
    return this.penIsDown;
  }

  /** Forget the changes, because the user does not want them. To be awaited before dispose. */
  async discardChanges(): Promise<void> {
    this.saved();
    await this.recoveryWork;
  }

  /** The document as a file. Call markSaved once it was really written. */
  save(): Uint8Array {
    const bytes = this.engine.save();
    this.exportedRevision = this.revision;
    return bytes;
  }

  /**
   * The result of the last save() is stored safely. Changes made in the meantime stay unsaved, and
   * the recovery copy is kept for them.
   */
  markSaved(): void {
    if (this.exportedRevision === this.revision) this.saved();
  }

  private saved(): void {
    this.modified = false;
    clearTimeout(this.recoveryTimer);
    this.firstUnsaved = 0;
    if (this.recovery) this.recoveryWork = this.recovery.clear().catch((e: unknown) => console.warn(e));
    this.notify();
  }

  // Crash recovery

  private recovery: Recovery | null = null;
  /** The latest removal of a copy. Never rejects. */
  private recoveryWork: Promise<void> = Promise.resolve();
  /** Stored with the recovery copy, to tell the user which note it is. */
  recoveryLabel = '';
  private recoveryTimer: ReturnType<typeof setTimeout> | undefined;
  /** When the oldest change happened that has no recovery copy yet. 0 if there is none. */
  private firstUnsaved = 0;

  /** False without HTTPS or without private file storage. Unsaved work is then lost in a crash. */
  get canRecover(): boolean {
    return this.recovery !== null;
  }

  /** Documents of closed or crashed windows that were never saved, newest first. */
  async findUnsaved(): Promise<UnsavedDocument[]> {
    return (await this.recovery?.find()) ?? [];
  }

  /** Open an unsaved document. Returns how many of its images could not be restored. */
  async restoreUnsaved(id: string): Promise<number> {
    if (!this.recovery) throw new Error('There is no recovery storage.');
    const { document: bytes, images } = await this.recovery.read(id);
    this.load(bytes);
    let missing = 0;
    for (const key of this.engine.bitmap_keys()) {
      const pixels = images.get(String(key));
      if (!pixels || !this.engine.restore_pixels(key, pixels)) missing++;
    }
    this.renderer.update();
    this.documentChanged();
    // Keep the old copy until this window has written its own
    if (await this.writeRecovery()) await this.recovery.discard(id);
    return missing;
  }

  async discardUnsaved(id: string): Promise<void> {
    await this.recovery?.discard(id);
  }

  private readonly onHidden = (): void => {
    if (document.visibilityState === 'hidden' && this.firstUnsaved) void this.writeRecovery();
  };

  private scheduleRecovery(): void {
    if (!this.recovery) return;
    const now = performance.now();
    this.firstUnsaved ||= now;
    clearTimeout(this.recoveryTimer);
    const wait = Math.min(RECOVERY_IDLE_MS, this.firstUnsaved + RECOVERY_MAX_MS - now);
    this.recoveryTimer = setTimeout(() => {
      // Never interrupt a stroke. The end of the stroke schedules this again.
      if (!this.penIsDown) void this.writeRecovery();
    }, Math.max(0, wait));
  }

  /** Returns whether a copy was written. */
  private async writeRecovery(): Promise<boolean> {
    if (!this.recovery || !this.modified) return false;
    clearTimeout(this.recoveryTimer);
    this.firstUnsaved = 0;
    const known = this.recovery.images;
    const images = [...this.engine.bitmap_keys()]
      .filter((key) => !known.has(String(key)))
      .flatMap((key) => {
        const pixels = this.engine.bitmap_pixels(key);
        return pixels ? [{ name: String(key), pixels }] : [];
      });
    try {
      await this.recovery.write(this.engine.save_for_recovery(), images, this.recoveryLabel);
      return true;
    } catch (error) {
      console.warn('The recovery copy could not be written.', error);
      return false;
    }
  }

  newDocument(): void {
    this.input.reset();
    this.engine.new_document();
    this.loaded();
  }

  /** Everything a new or loaded document needs after the engine changed. */
  private loaded(): void {
    this.revision++;
    this.renderer.clearLive();
    this.renderer.updateConfig();
    this.renderer.settleZoom();
    this.syncText();
    this.saved();
    this.loadMissingFonts();
    this.viewChanged();
  }

  // Tools and settings

  setTool(tool: PenStyle): void {
    this.input.reset();
    this.apply(this.engine.change_pen_style(tool, performance.now()));
  }

  /** Run what is assigned to a button, for buttons that are not handled by the editor itself. */
  runShortcut(key: ShortcutKey): void {
    this.apply(this.engine.shortcut_key(key, performance.now()));
  }

  get config(): EngineConfig {
    return JSON.parse(this.engine.engine_config()) as EngineConfig;
  }

  set config(config: EngineConfig) {
    this.apply(this.engine.set_engine_config(JSON.stringify(config), performance.now()));
    if (config.pen_sounds && !this.sounds) penSounds.prepare();
    this.sounds = config.pen_sounds;
  }

  /** Whether sounds are on, because the settings are too slow to read for every event. */
  private sounds = false;

  /** Show what a call to the engine changed. */
  private apply(bits: number): void {
    this.renderer.update();
    this.syncText();
    if (bits & MODIFIED) this.documentChanged();
    else this.notify();
    this.viewChanged();
  }

  // Text

  private async loadFonts(): Promise<void> {
    bundledFonts ??= loadBundledFonts();
    await bundledFonts;
    if (!this.disposed) this.apply(this.engine.fonts_changed());
  }

  /** Add a font file for this session. Returns the names of its families, or none if it is unusable. */
  addFont(file: Uint8Array): string[] {
    const names = this.engine.add_font(file);
    if (names.length > 0) extraFonts.push(file);
    for (const editor of editors) editor.apply(editor.engine.fonts_changed());
    return names;
  }

  /** Load missing fonts for Chinese, Japanese and Korean. Until they arrive, boxes are shown. */
  private loadMissingFonts(): void {
    for (const file of this.engine.cjk_files(false)) {
      void loadCjkFont(file, (bytes) => {
        // This note can be closed by now, but the fonts belong to all of them
        const engine = new WebEngine();
        engine.add_font(bytes);
        engine.free();
        for (const editor of editors) editor.apply(editor.engine.fonts_changed());
      });
    }
  }

  get fontFamilies(): string[] {
    return this.engine.font_families();
  }

  /** Focus, position and blinking of the text cursor. */
  private syncText(): void {
    clearInterval(this.blinkTimer);
    if (!this.active || !this.engine.accepts_text()) {
      this.textInput.blur();
      return;
    }
    const cursor = this.engine.text_cursor();
    if (cursor) this.textInput.moveTo(cursor[0]!, cursor[1]!, cursor[3]! - cursor[1]!);
    if (!this.penIsDown) this.textInput.focus();
    this.blinkTimer = setInterval(() => {
      this.engine.blink_text_cursor();
      this.renderer.requestOverlay();
    }, BLINK_MS);
  }

  editText(remove: number, insert: string): void {
    const now = performance.now();
    let bits = 0;
    this.engine.set_modifiers(0);
    for (let i = 0; i < remove; i++) bits |= this.engine.key_pressed('Backspace', now);
    if (insert) bits |= this.engine.text_input(insert, now);
    if (this.sounds) penSounds.key(insert ? null : 'Backspace');
    this.apply(bits);
    if (cjk_files_for(insert).length > 0) this.loadMissingFonts();
  }

  /** Insert text at the cursor, or as a new text on the visible part of the page or at a position. */
  insertText(text: string, at?: { x: number; y: number }): void {
    const [clean, now] = [text.replace(/\r\n?/g, '\n'), performance.now()];
    if (at) {
      const [ox, oy, zoom] = this.engine.view() as unknown as [number, number, number];
      this.apply(this.engine.insert_text_at(clean, (ox + at.x) / zoom, (oy + at.y) / zoom, now));
    } else this.apply(this.engine.insert_text(clean, now));
    this.textInput.reset();
    this.loadMissingFonts();
  }

  /** Format the selected text. Without a selection, the whole text and all new ones. */
  setTextAttribute(attribute: TextAttribute): void {
    this.apply(this.engine.set_text_attribute(JSON.stringify(attribute), performance.now()));
  }

  /** Add a format to the selected text, or remove it. */
  toggleTextAttribute(attribute: TextAttribute): void {
    this.apply(this.engine.toggle_text_attribute(JSON.stringify(attribute), performance.now()));
  }

  removeTextAttributes(): void {
    this.apply(this.engine.remove_text_attributes(performance.now()));
  }

  setTextAlignment(alignment: TextAlignment): void {
    this.apply(this.engine.set_text_alignment(alignment, performance.now()));
  }

  // Clipboard

  /** Whether the event belongs to a text field of the interface instead of the page. */
  private isElsewhere(e: Event): boolean {
    const el = e.target;
    if (el === this.textInput.element || !(el instanceof HTMLElement)) return false;
    return el.isContentEditable || el.matches('input, textarea, select');
  }

  /** Copy or cut what is selected, for menus. */
  copySelection(cut = false): void {
    document.execCommand(cut ? 'cut' : 'copy');
  }

  /** Paste, for menus. The position is in the drawing area, in CSS pixels. */
  async paste(at?: { x: number; y: number }): Promise<void> {
    const items = await navigator.clipboard.read().catch(() => []);
    for (const item of items) {
      const image = item.types.find((type) => type.startsWith('image/'));
      if (image) {
        const bytes = new Uint8Array(await (await item.getType(image)).arrayBuffer());
        await this.transfer.insertImage({ bytes, name: image.includes('svg') ? 'image.svg' : 'image.png' }, at);
        return;
      }
      if (item.types.includes('text/plain')) {
        const text = await (await item.getType('text/plain')).text();
        if (text) return this.insertText(text);
      }
    }
    // Browsers do not hand out our own format here
    if (copiedStrokes !== null) this.pasteStrokes(copiedStrokes, at);
  }

  private pasteStrokes(strokes: string, at = { x: this.host.clientWidth * 0.25, y: this.host.clientHeight * 0.25 }): void {
    const [ox, oy, zoom] = this.engine.view() as unknown as [number, number, number];
    this.apply(this.engine.paste_strokes(strokes, (ox + at.x) / zoom, (oy + at.y) / zoom, false, performance.now()));
    this.loadMissingFonts();
  }

  private readonly onCopy = (e: ClipboardEvent): void => {
    if (!this.active || this.isElsewhere(e) || this.penIsDown) return;
    const text = this.engine.copy_text();
    const strokes = text === undefined ? this.engine.copy_strokes() : undefined;
    if (text !== undefined) e.clipboardData?.setData('text/plain', text);
    else if (strokes !== undefined) {
      e.clipboardData?.setData(STROKES_MIME, strokes);
      copiedStrokes = strokes;
    }
    // The hidden field must never end up in the clipboard
    else if (!this.textInput.focused) return;
    e.preventDefault();
    if (e.type === 'cut') this.apply(this.engine.cut_selection(performance.now()));
    this.textInput.reset();
  };

  private readonly onPaste = (e: ClipboardEvent): void => {
    if (!this.active || this.isElsewhere(e) || this.penIsDown) return;
    const strokes = e.clipboardData?.getData(STROKES_MIME);
    const text = e.clipboardData?.getData('text/plain');
    if (!strokes && !text) return;
    e.preventDefault();
    if (strokes) {
      this.pasteStrokes(strokes);
    } else if (text) this.insertText(text);
  };

  /** Settings of the drawing area that do not belong to a pen. */
  setView(options: { blockPinchZoom: boolean; inertia: boolean; respectBorders: boolean }): void {
    this.input.options.blockPinchZoom = options.blockPinchZoom;
    this.input.options.inertia = options.inertia;
    this.engine.set_respect_borders(options.respectBorders);
  }

  /** The second side button of a pen moves the page. When off, it uses its shortcut, like desktop. */
  setSecondButtonMovesPage(on: boolean): void {
    this.input.options.secondButtonMovesPage = on;
  }

  // View, read by the scrollbars

  /**
   * The part of the document that is visible, in document coordinates. The camera's offset is the
   * top-left of the view in document coordinates, scaled by the zoom (see paste()).
   */
  get viewport(): { x: number; y: number; width: number; height: number } {
    const view = this.engine.view();
    const zoom = view[2] ?? 1;
    return {
      x: (view[0] ?? 0) / zoom,
      y: (view[1] ?? 0) / zoom,
      width: this.host.clientWidth / zoom,
      height: this.host.clientHeight / zoom,
    };
  }

  /** The bounds of the document, in document coordinates. */
  get documentBounds(): { x: number; y: number; width: number; height: number } {
    const b = this.engine.document_bounds();
    return { x: b[0] ?? 0, y: b[1] ?? 0, width: (b[2] ?? 0) - (b[0] ?? 0), height: (b[3] ?? 0) - (b[1] ?? 0) };
  }

  /** Move the visible part so that its top-left corner is at this point of the document. */
  scrollTo(x: number, y: number): void {
    if (this.disposed || this.penIsDown || !Number.isFinite(x) || !Number.isFinite(y)) return;
    const zoom = this.engine.view()[2] ?? 1;
    this.engine.set_view_offset(x * zoom, y * zoom);
    this.renderer.update();
    this.viewChanged();
  }

  /** Called when the visible part of the document changed: panned, zoomed, resized or loaded. */
  onViewChange(listener: () => void): () => void {
    this.viewListeners.add(listener);
    return () => this.viewListeners.delete(listener);
  }

  /** Tells the listeners about a new visible part, but only when it really changed. */
  private viewChanged(): void {
    if (this.viewListeners.size === 0 || this.disposed) return;
    const v = this.viewport;
    const b = this.documentBounds;
    const key = v.x + ',' + v.y + ',' + v.width + ',' + v.height + ',' + b.x + ',' + b.y + ',' + b.width + ',' + b.height;
    if (key === this.viewKey) return;
    this.viewKey = key;
    for (const listener of this.viewListeners) listener();
  }

  private menuListener: ((x: number, y: number) => void) | null = null;

  /** Called when a finger rests on the page. The position is in the drawing area. */
  onContextMenu(listener: (x: number, y: number) => void): void {
    this.menuListener = listener;
  }

  contextMenu(x: number, y: number): void {
    this.menuListener?.(x, y);
  }

  setTouchDrawing(on: boolean): void {
    if (this.input.options.touchDrawing === on) return;
    this.input.options.touchDrawing = on;
    this.input.reset();
    this.notify();
  }

  get brush(): BrushConfig {
    return JSON.parse(this.engine.brush_config()) as BrushConfig;
  }

  set brush(config: BrushConfig) {
    this.engine.set_brush_config(JSON.stringify(config));
  }

  get eraser(): EraserConfig {
    return JSON.parse(this.engine.eraser_config()) as EraserConfig;
  }

  set eraser(config: EraserConfig) {
    this.engine.set_eraser_config(JSON.stringify(config));
  }

  get documentConfig(): DocumentConfig {
    return JSON.parse(this.engine.document_config()) as DocumentConfig;
  }

  set documentConfig(config: DocumentConfig) {
    this.engine.set_document_config(JSON.stringify(config));
    this.renderer.updateConfig();
    this.documentChanged();
  }

  undo(): void {
    this.apply(this.engine.undo(performance.now()) | MODIFIED);
  }

  redo(): void {
    this.apply(this.engine.redo(performance.now()) | MODIFIED);
  }

  // Selection and pages

  selectAll(): void {
    this.apply(this.engine.select_all(performance.now()));
  }

  deselectAll(): void {
    this.apply(this.engine.deselect_all(performance.now()));
  }

  duplicateSelection(): void {
    this.apply(this.engine.duplicate_selection(performance.now()));
  }

  deleteSelection(): void {
    this.apply(this.engine.trash_selection(performance.now()));
  }

  invertSelectionColors(): void {
    this.apply(this.engine.invert_selection_colors(performance.now()));
  }

  colorSelection(target: 'stroke' | 'fill', { r, g, b, a }: Color): void {
    this.apply(this.engine.color_selection(target === 'fill', r, g, b, a, performance.now()));
  }

  /** Remove everything. Can be undone. */
  clear(): void {
    this.apply(this.engine.clear_document(performance.now()));
  }

  returnToOrigin(): void {
    this.apply(this.engine.return_to_origin());
  }

  resizeToFitContent(): void {
    this.apply(this.engine.resize_to_fit_content());
  }

  /** The page with a margin on both sides fills the width of the view. */
  zoomToPageWidth(): void {
    const margin = 96;
    this.zoomTo(this.host.clientWidth / (this.documentConfig.format.width + 2 * margin));
    this.returnToOrigin();
  }

  addPage(): void {
    this.apply(this.engine.add_page());
  }

  removePage(): void {
    this.apply(this.engine.remove_page(performance.now()));
  }

  // Keyboard

  /** Returns whether the key was used. Not to be called while a text field has the focus. */
  keyDown(e: KeyboardEvent): boolean {
    this.input.readModifiers(e);
    if (this.penIsDown) return false;
    if (e.key === ' ' && (e.ctrlKey || e.metaKey)) {
      this.runShortcut('keyboard_ctrl_space');
      return true;
    }
    const typing = this.engine.accepts_text();
    if (typing && (e.ctrlKey || e.metaKey) && !e.altKey) {
      const format = TEXT_SHORTCUTS[e.key.toLowerCase()];
      if (format) {
        this.toggleTextAttribute(format);
        return true;
      }
    }
    const { key, bits } = typing ? textKey(e, IS_MAC) : { key: e.key, bits: modifierBits(e) };
    this.engine.set_modifiers(bits);
    const result = this.engine.key_pressed(key, performance.now());
    this.engine.set_modifiers(modifierBits(e));
    if (result & HANDLED) {
      this.textInput.reset();
      if (typing && this.sounds) penSounds.key(key);
    }
    if (result & ~1) this.apply(result);
    return (result & HANDLED) !== 0;
  }

  keyUp(e: KeyboardEvent): void {
    this.input.readModifiers(e);
  }

  // View

  panBy(dx: number, dy: number): void {
    // Moving the page under an unfinished stroke would tear the two apart
    if (this.penIsDown) return;
    const view = this.engine.view();
    this.engine.set_view_offset(view[0]! + dx, view[1]! + dy);
    this.renderer.update();
    this.viewChanged();
  }

  zoomBy(factor: number, x: number, y: number): void {
    this.zoomTo(this.engine.view()[2]! * factor, x, y);
  }

  /** Zoom around a point of the view, by default its centre. */
  zoomTo(zoom: number, x = this.host.clientWidth / 2, y = this.host.clientHeight / 2): void {
    if (this.disposed || this.penIsDown || !Number.isFinite(zoom)) return;
    this.engine.zoom_around(zoom, x, y);
    this.renderer.update();
    this.viewChanged();
    clearTimeout(this.zoomTimer);
    this.zoomTimer = setTimeout(() => this.renderer.settleZoom(), ZOOM_SETTLE_MS);
    this.notify();
  }

  // Pen, called by the input handling

  private penIsDown = false;
  /** Whether the current contact draws a brush stroke. */
  private inking = false;
  /** What the current contact changed so far. */
  private contact = 0;
  private brushSound: 'marker' | 'brush' | null = null;

  penDown(button: PenButton, sample: Float64Array): boolean {
    this.renderer.clearLive();
    this.contact = this.engine.pen_down(button, sample);
    this.penIsDown = (this.contact & HANDLED) !== 0;
    const tool = this.engine.pen_style();
    this.inking = this.penIsDown && tool === 'brush';
    if (this.penIsDown && tool === 'typewriter') this.contact |= this.countClick(sample);
    if (this.inking) this.renderer.drawLive();
    else this.apply(this.contact);
    // For the cursor
    if (this.penIsDown) this.host.dataset['drawing'] = '';
    this.brushSound = null;
    if (this.inking && this.sounds) {
      this.brushSound = this.brush.style === 'marker' ? 'marker' : 'brush';
      penSounds[this.brushSound]();
    }
    return this.penIsDown;
  }

  /** Double clicks select a word, triple clicks a line. */
  private countClick(sample: Float64Array): number {
    const [x, y, , time] = sample as unknown as [number, number, number, number];
    const last = this.lastClick;
    const again = time - last.time < MULTI_CLICK_MS && Math.hypot(x - last.x, y - last.y) < MULTI_CLICK_PX;
    this.lastClick = { time, x, y, count: again ? last.count + 1 : 1 };
    this.textInput.reset();
    return again ? this.engine.select_text_at_cursor(this.lastClick.count > 2) : 0;
  }

  penMove(samples: Float64Array): void {
    const bits = this.engine.pen_move(samples);
    this.contact |= bits;
    if (this.brushSound === 'brush') penSounds.brush();
    if (this.inking) this.renderer.drawLive();
    else this.renderer.update();
    if (bits & VIEW) this.notify();
  }

  penUp(sample: Float64Array): void {
    this.contact |= this.engine.pen_up(sample);
    this.penIsDown = false;
    delete this.host.dataset['drawing'];
    if (this.inking) this.renderer.finishLive(true);
    else this.renderer.update(true);
    this.syncText();
    if (this.contact & MODIFIED) this.documentChanged();
    else this.notify();
  }

  penDiscard(): void {
    const bits = this.contact | this.engine.pen_discard(performance.now());
    this.penIsDown = false;
    delete this.host.dataset['drawing'];
    this.renderer.clearLive();
    this.renderer.update();
    if (!this.inking && bits & MODIFIED) this.documentChanged();
    else this.notify();
  }

  penHover(eraserEnd: boolean, sample: Float64Array): void {
    const before = this.engine.pen_style();
    this.engine.pen_hover(eraserEnd, sample);
    // Hovering with the eraser end changes the pen
    if (this.engine.pen_style() !== before) this.apply(0);
    else this.renderer.requestOverlay();
  }

  penLeave(): void {
    this.engine.pen_leave(performance.now());
    this.renderer.requestOverlay();
  }

  setModifiers(bits: number): void {
    this.engine.set_modifiers(bits);
  }

  longPress(): void {
    this.runShortcut('touch_two_finger_long_press');
  }
}
