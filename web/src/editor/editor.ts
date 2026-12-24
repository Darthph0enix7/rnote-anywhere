// Connects engine, renderer and input. The user interface only talks to this class.

import init, { WebEngine } from '../engine-pkg/ink_web';
import wasmUrl from '../engine-pkg/ink_web_bg.wasm?url';
import type { Color, DocumentConfig } from './background';
import type { BrushConfig, EngineConfig, EraserConfig, PenStyle, ShortcutKey } from './config';
import { PointerInput, type InputTarget, type PenButton } from './input';
import { Recovery, type UnsavedDocument } from './recovery';
import { Renderer } from './renderer';
import { layoutText, type TextStroke } from './text';

export type * from './config';

/** Bits returned by the engine. The numbers must match engine/crates/ink-web/src/lib.rs. */
const VIEW = 2;
const MODIFIED = 4;
const HANDLED = 32;

export interface EditorState {
  /** The pen in use, including one that is only active while a button is held. */
  tool: PenStyle;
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

export class Editor implements InputTarget {
  private readonly renderer: Renderer;
  private readonly input: PointerInput;
  private readonly observer: ResizeObserver;
  private readonly listeners = new Set<(state: EditorState) => void>();
  private zoomTimer: ReturnType<typeof setTimeout> | undefined;
  private modified = false;
  /** Counts changes, to notice those made while a file is being written. */
  private revision = 0;
  private exportedRevision = -1;
  private notifyQueued = false;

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
    this.observer = new ResizeObserver(() => this.resize());
    this.observer.observe(host);
    document.addEventListener('visibilitychange', this.onHidden);
    this.resize();
  }

  dispose(): void {
    clearTimeout(this.zoomTimer);
    clearTimeout(this.recoveryTimer);
    document.removeEventListener('visibilitychange', this.onHidden);
    this.recovery?.close();
    this.input.dispose();
    this.observer.disconnect();
  }

  private resize(): void {
    const { width, height } = this.host.getBoundingClientRect();
    const dpr = window.devicePixelRatio || 1;
    this.engine.set_view_size(width, height, dpr);
    this.renderer.resize(width, height, dpr);
    this.renderer.update();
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
    this.measureTexts();
    this.loaded();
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
    void this.recovery?.clear();
    this.notify();
  }

  // Crash recovery

  private recovery: Recovery | null = null;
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
      await this.recovery.write(this.engine.save_for_recovery(), images);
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

  /** The engine can not measure text itself, but has to know which area it covers. */
  private measureTexts(): void {
    const ctx = document.createElement('canvas').getContext('2d');
    if (!ctx) return;
    for (const key of this.engine.text_keys()) {
      const json = this.engine.text_data(key);
      if (!json) continue;
      const stroke = JSON.parse(json) as TextStroke;
      const { width, height } = layoutText(ctx, stroke);
      this.engine.set_text_size(key, Math.max(width, stroke.text_style.max_width ?? 0), height);
    }
  }

  /** Everything a new or loaded document needs after the engine changed. */
  private loaded(): void {
    this.renderer.clearLive();
    this.renderer.updateConfig();
    this.renderer.settleZoom();
    this.saved();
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
  }

  /** Show what a call to the engine changed. */
  private apply(bits: number): void {
    this.renderer.update();
    if (bits & MODIFIED) this.documentChanged();
    else this.notify();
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
    const bits = this.engine.key_pressed(e.key, performance.now());
    if (bits & ~1) this.apply(bits);
    return (bits & HANDLED) !== 0;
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
  }

  zoomBy(factor: number, x: number, y: number): void {
    this.zoomTo(this.engine.view()[2]! * factor, x, y);
  }

  /** Zoom around a point of the view, by default its centre. */
  zoomTo(zoom: number, x = this.host.clientWidth / 2, y = this.host.clientHeight / 2): void {
    if (this.penIsDown || !Number.isFinite(zoom)) return;
    this.engine.zoom_around(zoom, x, y);
    this.renderer.update();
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

  penDown(button: PenButton, sample: Float64Array): boolean {
    this.renderer.clearLive();
    this.contact = this.engine.pen_down(button, sample);
    this.penIsDown = (this.contact & HANDLED) !== 0;
    this.inking = this.penIsDown && this.engine.pen_style() === 'brush';
    if (this.inking) this.renderer.drawLive();
    else this.apply(this.contact);
    return this.penIsDown;
  }

  penMove(samples: Float64Array): void {
    const bits = this.engine.pen_move(samples);
    this.contact |= bits;
    if (this.inking) this.renderer.drawLive();
    else this.renderer.update();
    if (bits & VIEW) this.notify();
  }

  penUp(sample: Float64Array): void {
    this.contact |= this.engine.pen_up(sample);
    this.penIsDown = false;
    if (this.inking) this.renderer.finishLive(true);
    else this.renderer.update(true);
    if (this.contact & MODIFIED) this.documentChanged();
    else this.notify();
  }

  penDiscard(): void {
    const bits = this.contact | this.engine.pen_discard(performance.now());
    this.penIsDown = false;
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
