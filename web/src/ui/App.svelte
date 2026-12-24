<script lang="ts">
  import { onMount, tick } from 'svelte';
  import type { Color, DocumentConfig } from '../editor/background';
  import {
    Editor,
    type BrushConfig,
    type BrushStyle,
    type EditorState,
    type EraserConfig,
    type PressureCurve,
  } from '../editor/editor';
  import Icon from './Icon.svelte';
  import { readLeftHanded, storeLeftHanded } from './preferences';
  import { SWATCHES, cssRgba, fromRgba, hex as toHex, parseHex, sameColor, toRgba, type Rgba, type Swatch } from './color';
  import {
    defaultFileName,
    download,
    hasOpenPicker,
    hasSavePicker,
    isCancelled,
    openWithPicker,
    pickWithInput,
    readPicked,
    saveWithPicker,
    withExtension,
    type SavedFile,
  } from './files';
  import {
    MAX_DPI,
    MAX_SIZE,
    MIN_DPI,
    MIN_SIZE,
    PRESETS,
    detectPreset,
    orientationOf,
    parseBounded,
    presetSize,
    type FormatPreset,
  } from './pages';

  // ---- Types local to the interface -------------------------------------

  type SidePanel = 'brush' | 'eraser' | 'page' | null;
  type MenuName = 'file' | null;
  type Layout = DocumentConfig['layout'];
  type Pattern = DocumentConfig['background']['pattern'];

  interface Toast {
    id: number;
    message: string;
    kind: 'info' | 'error';
    action?: { label: string; run: () => void };
  }
  interface Confirm {
    title: string;
    text: string;
    /** Labels of the safe and the destructive button. */
    keep: string;
    discard: string;
    action: () => void;
  }
  interface RecoveryPrompt {
    id: string;
    time: number;
  }
  interface QuickWidth {
    value: number;
    label: string;
  }

  // ---- Constants ---------------------------------------------------------

  const QUICK_WIDTHS: QuickWidth[] = [
    { value: 2, label: 'Thin' },
    { value: 6, label: 'Medium' },
    { value: 12, label: 'Thick' },
  ];
  const ERASER_QUICK: QuickWidth[] = [
    { value: 8, label: 'Small' },
    { value: 16, label: 'Medium' },
    { value: 32, label: 'Large' },
  ];

  const STYLES: BrushStyle[] = ['solid', 'marker', 'textured'];
  const STYLE_LABELS: Record<BrushStyle, string> = {
    marker: 'Marker',
    solid: 'Solid',
    textured: 'Textured',
  };
  const STYLE_HINTS: Record<BrushStyle, string> = {
    marker: 'See-through highlighter',
    solid: 'Even ink in full colour',
    textured: 'Rough, grainy ink like chalk',
  };
  const CURVES: PressureCurve[] = ['const', 'linear', 'sqrt', 'cbrt', 'pow2', 'pow3'];
  const CURVE_LABELS: Record<PressureCurve, string> = {
    const: 'Even',
    linear: 'Linear',
    sqrt: 'Soft',
    cbrt: 'Softer',
    pow2: 'Firm',
    pow3: 'Very firm',
  };
  const CURVE_HINTS: Record<PressureCurve, string> = {
    const: 'Same width however hard you press',
    linear: 'Width grows with pressure',
    sqrt: 'A light touch gives a thicker line',
    cbrt: 'A light touch gives a thick line straight away',
    pow2: 'Thin unless you press firmly',
    pow3: 'Thin unless you press very firmly',
  };
  const BUILDERS: Array<BrushConfig['builder_type']> = ['simple', 'curved', 'modeled'];
  const BUILDER_LABELS: Record<BrushConfig['builder_type'], string> = {
    simple: 'Basic',
    curved: 'Smooth',
    modeled: 'Shaped',
  };
  const BUILDER_HINTS: Record<BrushConfig['builder_type'], string> = {
    simple: 'Every point joined by a straight line, sharp corners',
    curved: 'Round curves through the points',
    modeled: 'Follows the pen closely, best for writing',
  };
  const LAYOUT_OPTIONS: Array<{ value: Layout; label: string }> = [
    { value: 'fixed_size', label: 'Fixed pages' },
    { value: 'continuous_vertical', label: 'Endless scroll' },
    { value: 'semi_infinite', label: 'Grows right and down' },
    { value: 'infinite', label: 'Infinite canvas' },
  ];
  const PATTERN_OPTIONS: Array<{ value: Pattern; label: string }> = [
    { value: 'none', label: 'None' },
    { value: 'lines', label: 'Lines' },
    { value: 'grid', label: 'Grid' },
    { value: 'dots', label: 'Dots' },
    { value: 'isometric_grid', label: 'Triangles' },
    { value: 'isometric_dots', label: 'Hexagons' },
  ];

  const TOAST_MS = 4200;

  /** Quick background colours: plain paper tones. */
  const PAPER_SWATCHES: Swatch[] = [
    { name: 'White', color: { r: 1, g: 1, b: 1, a: 1 } },
    { name: 'Cream', color: { r: 0.984, g: 0.957, b: 0.902, a: 1 } },
    { name: 'Grey', color: { r: 0.898, g: 0.898, b: 0.898, a: 1 } },
    { name: 'Dark grey', color: { r: 0.243, g: 0.247, b: 0.263, a: 1 } },
    { name: 'Black', color: { r: 0, g: 0, b: 0, a: 1 } },
  ];
  const PAGE_SWATCHES = PAPER_SWATCHES;
  /** Quick pattern colours: faint inks that print well on paper. */
  const PATTERN_SWATCHES: Swatch[] = [
    { name: 'Light blue', color: { r: 0.8, g: 0.9, b: 1, a: 1 } },
    { name: 'Light grey', color: { r: 0.847, g: 0.847, b: 0.847, a: 1 } },
    { name: 'Green rule', color: { r: 0.6, g: 0.85, b: 0.7, a: 1 } },
    { name: 'Red rule', color: { r: 1, g: 0.75, b: 0.75, a: 1 } },
    { name: 'Blue ink', color: { r: 0.6, g: 0.75, b: 0.95, a: 1 } },
  ];

  // ---- State -------------------------------------------------------------

  let editor = $state<Editor | null>(null);
  let editorState = $state<EditorState>({
    tool: 'brush',
    selected: 0,
    touchDrawing: false,
    canUndo: false,
    canRedo: false,
    zoom: 1,
    modified: false,
  });

  let brush = $state<BrushConfig>({
    builder_type: 'simple',
    style: 'solid',
    marker_options: { stroke_width: 12, stroke_color: { r: 0, g: 0, b: 0, a: 0.5 }, pressure_curve: 'const' },
    solid_options: { stroke_width: 2, stroke_color: { r: 0, g: 0, b: 0, a: 1 }, pressure_curve: 'linear' },
    textured_options: { stroke_width: 6, stroke_color: { r: 0, g: 0, b: 0, a: 1 }, pressure_curve: 'linear', density: 5 },
    texture: 'dots',
  });
  let eraser = $state<EraserConfig>({ width: 12, style: 'trash_colliding_strokes' });
  let doc = $state<DocumentConfig>(defaultDocument());

  let panel = $state<SidePanel>(null);
  let menu = $state<MenuName>(null);

  let leftHanded = $state(false);
  let narrow = $state(false);

  let fileHandle = $state<FileSystemFileHandle | null>(null);
  let fileName = $state(defaultFileName());
  let busy = $state('');
  let startupError = $state('');
  let toast = $state<Toast | null>(null);
  let dropActive = $state(false);
  let dragDepth = 0;
  let confirm = $state<Confirm | null>(null);
  let recoveryPrompt = $state<RecoveryPrompt | null>(null);
  let dialog = $state<HTMLDivElement | null>(null);

  // Put focus on the dialog so that Escape and Tab work inside it.
  $effect(() => {
    if (confirm && dialog && !dialog.contains(document.activeElement)) {
      dialog.querySelector<HTMLButtonElement>('[data-testid="confirm-cancel"]')?.focus();
    }
  });

  let stage = $state<HTMLDivElement | null>(null);
  let fileInput = $state<HTMLInputElement | null>(null);
  let brushTool = $state<HTMLButtonElement | null>(null);

  let toastTimer: ReturnType<typeof setTimeout> | undefined;
  let toastId = 0;
  let unsubscribe: (() => void) | undefined;
  let offPointer: (() => void) | undefined;

  // Values typed into the number boxes, kept as text while the user types.
  let brushWidthText = $state('');
  let eraserWidthText = $state('');
  let pageWidthText = $state('');
  let pageHeightText = $state('');
  let pageDpiText = $state('');
  let patternWidthText = $state('1');

  // ---- Derived -----------------------------------------------------------

  const side = $derived(leftHanded ? 'right' : 'left');
  const toolbarPlacement = $derived(narrow ? 'bottom' : side);
  const activeOptions = $derived(
    brush.style === 'marker'
      ? brush.marker_options
      : brush.style === 'solid'
        ? brush.solid_options
        : brush.textured_options,
  );
  const activeWidth = $derived(activeOptions.stroke_width);
  const activeColor = $derived<Color>(activeOptions.stroke_color ?? { r: 0, g: 0, b: 0, a: 1 });
  const activeRgba = $derived(toRgba(activeColor));
  const preset = $derived(detectPreset(doc.format.width, doc.format.height, doc.format.dpi));
  const orientation = $derived(orientationOf(doc.format.width, doc.format.height));
  const zoomText = $derived(`${Math.round(editorState.zoom * 100)}%`);
  const patternNeedsWidth = $derived(doc.background.pattern === 'grid' || doc.background.pattern === 'dots');

  // ---- Toasts and messages ----------------------------------------------

  function showToast(message: string, kind: Toast['kind'] = 'info', action?: Toast['action']): void {
    clearTimeout(toastTimer);
    toastId++;
    toast = { id: toastId, message, kind, action };
    toastTimer = setTimeout(() => (toast = null), TOAST_MS);
  }

  function fail(message: string): void {
    showToast(message, 'error');
  }

  // ---- Startup -----------------------------------------------------------

  function defaultDocument(): DocumentConfig {
    return {
      format: {
        width: 1123,
        height: 1587,
        dpi: 96,
        orientation: 'portrait',
        border_color: { r: 0.867, g: 0.867, b: 0.855, a: 1 },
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
    };
  }

  function widthOf(config: BrushConfig, style: BrushStyle): number {
    return style === 'marker'
      ? config.marker_options.stroke_width
      : style === 'solid'
        ? config.solid_options.stroke_width
        : config.textured_options.stroke_width;
  }

  function syncFromEditor(): void {
    if (!editor) return;
    brush = editor.brush;
    eraser = editor.eraser;
    doc = editor.documentConfig;
    editorState = editor.state;
    brushWidthText = String(widthOf(brush, brush.style));
    eraserWidthText = String(eraser.width);
    pageWidthText = String(doc.format.width);
    pageHeightText = String(doc.format.height);
    pageDpiText = String(doc.format.dpi);
    patternWidthText = String(doc.background.pattern_width ?? 1);
  }

  onMount(() => {
    const media = window.matchMedia('(max-width: 600px)');
    const onMedia = () => (narrow = media.matches);
    onMedia();
    media.addEventListener('change', onMedia);

    leftHanded = readLeftHanded();
    const onBeforeUnload = (e: BeforeUnloadEvent) => {
      if (editorState.modified) {
        e.preventDefault();
        e.returnValue = '';
      }
    };
    window.addEventListener('keydown', onKeyDown);
    window.addEventListener('pointerdown', onWindowPointerDown, true);
    window.addEventListener('beforeunload', onBeforeUnload);
    window.addEventListener('dragenter', onDragEnter);
    window.addEventListener('dragover', onDragOver);
    window.addEventListener('dragleave', onDragLeave);
    window.addEventListener('drop', onDrop);

    let cancelled = false;
    const host = stage;
    if (!host) throw new Error('The drawing area is missing.');
    Editor.create(host)
      .then((created) => {
        if (cancelled) {
          created.dispose();
          return;
        }
        editor = created;
        unsubscribe = created.subscribe((state) => {
          editorState = state;
        });
        // The editor tells the interface before it handles a pointer: close panels first,
        // so the stroke that closes them is still drawn.
        offPointer = created.onPointerDown((e) => {
          if (panel !== null) panel = null;
          if (menu !== null) menu = null;
          if (e.pointerType === 'touch' && !e.isPrimary) return;
        });
        syncFromEditor();
        // Work left from a closed or crashed window: offer it, without blocking anything.
        if (created.canRecover) {
          void offerRecovery();
        } else {
          // Unsaved work is only protected over HTTPS with private file storage.
          if (!window.isSecureContext) {
            showToast('Unsaved work is not protected on this connection. Use HTTPS to keep a recovery copy.', 'info', {
              label: 'Got it',
              run: () => (toast = null),
            });
          }
        }
      })
      .catch((error: unknown) => {
        startupError =
          'The drawing engine could not start. ' +
          (error instanceof Error ? error.message : 'Reload the page to try again.');
      });

    return () => {
      cancelled = true;
      unsubscribe?.();
      offPointer?.();
      editor?.dispose();
      clearTimeout(toastTimer);
      media.removeEventListener('change', onMedia);
      window.removeEventListener('keydown', onKeyDown);
      window.removeEventListener('pointerdown', onWindowPointerDown, true);
      window.removeEventListener('beforeunload', onBeforeUnload);
      window.removeEventListener('dragenter', onDragEnter);
      window.removeEventListener('dragover', onDragOver);
      window.removeEventListener('dragleave', onDragLeave);
      window.removeEventListener('drop', onDrop);
    };
  });

  // ---- Panels: open, close, move focus --------------------------------

  let sidebarEl = $state<HTMLElement | null>(null);

  // Move focus into the panel without putting it into a text box, so that shortcut keys
  // such as B and E keep working and nothing pops up a keyboard on a tablet.
  function focusPanelStart(): void {
    void tick().then(() => sidebarEl?.focus());
  }

  function openPanel(which: Exclude<SidePanel, null>): void {
    const already = panel === which;
    panel = which;
    menu = null;
    if (!already) focusPanelStart();
  }

  function closePanel(): void {
    if (panel === null) return;
    panel = null;
    requestAnimationFrame(() => brushTool?.focus());
  }

  function togglePanel(which: Exclude<SidePanel, null>): void {
    if (panel === which) closePanel();
    else openPanel(which);
  }

  // ---- Tools -------------------------------------------------------------

  function tapTool(tool: 'brush' | 'eraser'): void {
    const which: Exclude<SidePanel, null> = tool;
    if (panel === which) {
      closePanel();
      return;
    }
    if (editorState.tool !== tool) {
      editor?.setTool(tool);
      editorState = { ...editorState, tool };
    }
    openPanel(which);
  }

  function undo(): void {
    editor?.undo();
  }

  function redo(): void {
    editor?.redo();
  }

  // ---- Brush settings ----------------------------------------------------

  function updateBrush(next: BrushConfig, widthText?: string): void {
    brush = next;
    if (editor) editor.brush = next;
    if (widthText !== undefined) brushWidthText = widthText;
  }

  function withActive(options: Partial<BrushConfig['solid_options']> & { density?: number }): BrushConfig {
    if (brush.style === 'marker') return { ...brush, marker_options: { ...brush.marker_options, ...options } };
    if (brush.style === 'solid') return { ...brush, solid_options: { ...brush.solid_options, ...options } };
    return { ...brush, textured_options: { ...brush.textured_options, ...options } };
  }

  function setBrushStyle(style: BrushStyle): void {
    const next: BrushConfig = { ...brush, style };
    updateBrush(next, String(widthOf(next, style)));
  }

  function setBrushWidth(value: number): void {
    const width = Math.min(500, Math.max(0.1, Math.round(value * 100) / 100));
    updateBrush(withActive({ stroke_width: width }), String(width));
  }

  function commitBrushWidth(): void {
    const width = parseBounded(brushWidthText, 0.1, 500);
    if (width === null) {
      brushWidthText = String(activeWidth);
      return;
    }
    setBrushWidth(width);
    brushWidthText = String(brushWidthText.trim());
  }

  function setBrushColor(color: Rgba): void {
    updateBrush(withActive({ stroke_color: fromRgba(color) }));
  }

  function setCurve(curve: PressureCurve): void {
    updateBrush(withActive({ pressure_curve: curve }));
  }

  function setBuilder(builder_type: BrushConfig['builder_type']): void {
    updateBrush({ ...brush, builder_type });
  }

  function setDensity(density: number): void {
    const clamped = Math.min(100, Math.max(0.1, Math.round(density * 10) / 10));
    updateBrush(withActive({ density: clamped }));
  }

  function setTexture(texture: BrushConfig['texture']): void {
    updateBrush({ ...brush, texture });
  }

  // ---- Eraser settings ---------------------------------------------------

  function updateEraser(next: EraserConfig, widthText?: string): void {
    eraser = next;
    if (editor) editor.eraser = next;
    if (widthText !== undefined) eraserWidthText = widthText;
  }

  function setEraserWidth(value: number): void {
    const width = Math.min(500, Math.max(1, Math.round(value)));
    updateEraser({ ...eraser, width }, String(width));
  }

  function commitEraserWidth(): void {
    const width = parseBounded(eraserWidthText, 1, 500);
    if (width === null) {
      eraserWidthText = String(eraser.width);
      return;
    }
    setEraserWidth(width);
  }

  function setEraserStyle(style: EraserConfig['style']): void {
    updateEraser({ ...eraser, style });
  }

  // ---- Page settings -----------------------------------------------------

  function updateDoc(next: DocumentConfig): void {
    const changed = JSON.stringify(next) !== JSON.stringify(doc);
    doc = next;
    if (editor && changed) editor.documentConfig = next;
  }

  function applyPreset(id: FormatPreset): void {
    if (id === 'custom') return;
    const [width, height] = presetSize(id, orientation, doc.format.dpi);
    updateDoc({ ...doc, format: { ...doc.format, width, height, orientation: orientationOf(width, height) } });
    pageWidthText = String(width);
    pageHeightText = String(height);
  }

  function setOrientation(next: 'portrait' | 'landscape'): void {
    if (next === orientation) return;
    const width = doc.format.height;
    const height = doc.format.width;
    updateDoc({ ...doc, format: { ...doc.format, width, height, orientation: next } });
    pageWidthText = String(width);
    pageHeightText = String(height);
  }

  function setLayout(layout: Layout): void {
    updateDoc({ ...doc, layout });
  }

  function setPageNumber(which: 'width' | 'height' | 'dpi'): void {
    const text = which === 'width' ? pageWidthText : which === 'height' ? pageHeightText : pageDpiText;
    const value = parseBounded(text, which === 'dpi' ? MIN_DPI : MIN_SIZE, which === 'dpi' ? MAX_DPI : MAX_SIZE);
    if (value === null) return;
    if (which === 'dpi') {
      updateDoc({ ...doc, format: { ...doc.format, dpi: value } });
      return;
    }
    const width = which === 'width' ? value : doc.format.width;
    const height = which === 'height' ? value : doc.format.height;
    updateDoc({ ...doc, format: { ...doc.format, width, height, orientation: orientationOf(width, height) } });
    pageWidthText = String(width);
    pageHeightText = String(height);
  }

  type DocColor = 'page' | 'pattern' | 'border';

  function setFormatColor(which: DocColor, color: Rgba): void {
    if (which === 'page') updateDoc({ ...doc, background: { ...doc.background, color: fromRgba(color) } });
    else if (which === 'pattern') updateDoc({ ...doc, background: { ...doc.background, pattern_color: fromRgba(color) } });
    else updateDoc({ ...doc, format: { ...doc.format, border_color: fromRgba(color) } });
  }

  function setPattern(pattern: Pattern): void {
    updateDoc({ ...doc, background: { ...doc.background, pattern } });
  }

  function setPatternWidth(value: number): void {
    const width = Math.min(4, Math.max(0.25, Math.round(value * 100) / 100));
    updateDoc({ ...doc, background: { ...doc.background, pattern_width: width } });
    patternWidthText = String(width);
  }

  function commitPatternWidth(): void {
    const value = parseBounded(patternWidthText, 0.25, 4);
    if (value === null) {
      patternWidthText = String(doc.background.pattern_width ?? 1);
      return;
    }
    setPatternWidth(value);
  }

  function setPatternSize(which: 0 | 1, value: number): void {
    const size: [number, number] = [doc.background.pattern_size[0], doc.background.pattern_size[1]];
    size[which] = Math.min(128, Math.max(1, Math.round(value)));
    updateDoc({ ...doc, background: { ...doc.background, pattern_size: size } });
  }

  function setShowBorders(on: boolean): void {
    updateDoc({ ...doc, format: { ...doc.format, show_borders: on } });
  }

  // ---- File menu ---------------------------------------------------------

  function toggleMenu(which: Exclude<MenuName, null>): void {
    menu = menu === which ? null : which;
    if (menu !== null) panel = null;
  }

  /** Wrap a call that may block the page: paint the busy state first. */
  async function withBusy<T>(text: string, work: () => T): Promise<T> {
    busy = text;
    await tick();
    // Two frames let the browser paint the message before the work runs.
    await new Promise<void>((resolve) => requestAnimationFrame(() => resolve()));
    await new Promise<void>((resolve) => requestAnimationFrame(() => resolve()));
    try {
      return work();
    } finally {
      busy = '';
    }
  }

  function askDiscard(action: () => void, text = 'Discard the unsaved changes and continue?'): void {
    if (!editorState.modified) {
      action();
      return;
    }
    menu = null;
    confirm = {
      title: 'Unsaved changes',
      text,
      keep: 'Keep editing',
      discard: 'Discard changes',
      action: () => {
        confirm = null;
        action();
      },
    };
  }

  function loadBytes(bytes: Uint8Array, name: string, handle: FileSystemFileHandle | null): void {
    if (!editor) return;
    editor.load(bytes);
    fileHandle = handle;
    fileName = name;
    syncFromEditor();
  }

  async function openBytes(bytes: Uint8Array, name: string, handle: FileSystemFileHandle | null): Promise<void> {
    try {
      await withBusy('Opening…', () => loadBytes(bytes, name, handle));
    } catch (error) {
      fail(
        `${name} could not be opened. ` +
          (error instanceof Error && error.message ? error.message : 'It may be damaged or not an Rnote file.'),
      );
    }
  }

  /** Notes the user put off are not offered again until the next start. */
  const putOff = new Set<string>();

  /** Offer the newest unsaved note, if there is one. */
  async function offerRecovery(): Promise<void> {
    const found = (await editor?.findUnsaved().catch(() => [])) ?? [];
    const next = found.find(({ id }) => !putOff.has(id));
    recoveryPrompt = next ? { id: next.id, time: next.time } : null;
  }

  function putOffRecovery(prompt: RecoveryPrompt): void {
    putOff.add(prompt.id);
    void offerRecovery();
  }

  async function restoreRecovery(prompt: RecoveryPrompt): Promise<void> {
    if (!editor) return;
    recoveryPrompt = null;
    busy = 'Opening…';
    await tick();
    await new Promise<void>((resolve) => requestAnimationFrame(() => resolve()));
    await new Promise<void>((resolve) => requestAnimationFrame(() => resolve()));
    try {
      const missing = await editor.restoreUnsaved(prompt.id);
      fileHandle = null;
      fileName = defaultFileName();
      syncFromEditor();
      if (missing > 0) {
        showToast(`${missing} image${missing === 1 ? '' : 's'} in this note could not be restored.`);
      }
    } catch (error) {
      fail(
        'The unsaved note could not be restored. ' +
          (error instanceof Error ? error.message : 'It may be damaged.'),
      );
    } finally {
      busy = '';
    }
  }

  function deleteRecovery(prompt: RecoveryPrompt): void {
    confirm = {
      title: 'Delete the unsaved note?',
      text: `The note from ${formatWhen(prompt.time)} will be gone for good.`,
      keep: 'Keep it',
      discard: 'Delete note',
      action: () => {
        confirm = null;
        void (async () => {
          await editor?.discardUnsaved(prompt.id).catch(() => undefined);
          await offerRecovery();
        })();
      },
    };
  }

  function formatWhen(time: number): string {
    try {
      return new Date(time).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' });
    } catch {
      return 'earlier';
    }
  }

  function newDocument(): void {
    menu = null;
    askDiscard(() => {
      if (!editor) return;
      try {
        editor.newDocument();
        fileHandle = null;
        fileName = defaultFileName();
        syncFromEditor();
      } catch (error) {
        fail(
          'Could not start a new note. ' +
            (error instanceof Error ? error.message : 'Reload the page to try again.'),
        );
      }
    });
  }

  async function openDocument(): Promise<void> {
    menu = null;
    if (!editor) return;
    askDiscard(
      () => {
        void (async () => {
          try {
            if (hasOpenPicker()) {
              const result = await openWithPicker();
              if (result.status === 'cancelled') return;
              await openBytes(result.file.bytes, result.file.name, null);
            } else {
              const input = fileInput;
              if (!input) return;
              const file = await pickWithInput(input);
              if (!file) return;
              const opened = await readPicked(file);
              await openBytes(opened.bytes, opened.name, null);
            }
          } catch (error) {
            if (isCancelled(error)) return;
            fail(
              'The file could not be opened. ' +
                (error instanceof Error && error.message ? error.message : 'It may be damaged or not an Rnote file.'),
            );
          }
        })();
      },
      'Discard the unsaved changes and open another file?',
    );
  }

  async function openDropped(file: File): Promise<void> {
    if (!editor) return;
    if (!/\.rnote$/i.test(file.name)) {
      fail(`${file.name} is not an Rnote file. Open a file ending in .rnote.`);
      return;
    }
    try {
      const opened = await readPicked(file);
      await openBytes(opened.bytes, opened.name, null);
    } catch (error) {
      fail(
        `${file.name} could not be opened. ` +
          (error instanceof Error && error.message ? error.message : 'It may be damaged or not an Rnote file.'),
      );
    }
  }

  async function saveDocument(): Promise<void> {
    menu = null;
    if (!editor) return;
    try {
      const bytes = await withBusy('Saving…', () => editor!.save());
      // Only mark the note as saved once it was written: the picker can be cancelled.
      if (!hasSavePicker()) {
        const result = download(bytes, fileName);
        fileName = result.name;
        fileHandle = null;
        editor.markSaved();
        showToast(`Saved as a download named ${result.name}.`);
        return;
      }
      let result: SavedFile;
      try {
        result = await saveWithPicker(bytes, fileName, fileHandle);
      } catch (error) {
        if (isCancelled(error)) return;
        // A picker that refuses to open still leaves the download as a way out.
        const fallback = download(bytes, fileName);
        fileName = fallback.name;
        fileHandle = null;
        editor.markSaved();
        showToast(`Saved as a download named ${fallback.name}.`);
        return;
      }
      fileHandle = result.handle;
      fileName = withExtension(result.name);
      editor.markSaved();
      showToast(`Saved ${fileName}.`);
    } catch (error) {
      fail(
        'Could not save the note. ' +
          (error instanceof Error ? error.message : 'Try again.'),
      );
    }
  }

  // ---- Drag and drop -----------------------------------------------------

  function dragHasFiles(e: DragEvent): boolean {
    return Array.from(e.dataTransfer?.types ?? []).includes('Files');
  }

  function onDragEnter(e: DragEvent): void {
    if (!dragHasFiles(e)) return;
    e.preventDefault();
    dragDepth++;
    dropActive = true;
    menu = null;
  }

  function onDragOver(e: DragEvent): void {
    if (!dragHasFiles(e)) return;
    e.preventDefault();
    if (e.dataTransfer) e.dataTransfer.dropEffect = 'copy';
  }

  function onDragLeave(e: DragEvent): void {
    if (!dragHasFiles(e)) return;
    dragDepth = Math.max(0, dragDepth - 1);
    if (dragDepth === 0) dropActive = false;
  }

  function onDrop(e: DragEvent): void {
    if (!dragHasFiles(e)) return;
    e.preventDefault();
    dragDepth = 0;
    dropActive = false;
    const file = e.dataTransfer?.files?.[0];
    if (!file) return;
    askDiscard(() => {
      void openDropped(file);
    }, `Discard the unsaved changes and open ${file.name}?`);
  }

  // ---- Keyboard ----------------------------------------------------------

  function isTextEntry(target: EventTarget | null): boolean {
    const el = target as HTMLElement | null;
    if (!el) return false;
    if (el.isContentEditable) return true;
    if (el.tagName === 'TEXTAREA') return true;
    if (el.tagName === 'INPUT') {
      const type = (el as HTMLInputElement).type;
      return type !== 'range' && type !== 'checkbox' && type !== 'color';
    }
    return el.tagName === 'SELECT';
  }

  function onKeyDown(e: KeyboardEvent): void {
    if (e.key === 'Escape') {
      if (confirm) {
        confirm = null;
        e.preventDefault();
        return;
      }
      if (menu) {
        menu = null;
        e.preventDefault();
        return;
      }
      if (panel) {
        closePanel();
        e.preventDefault();
        return;
      }
      return;
    }
    if (isTextEntry(e.target)) return;
    if (e.altKey) return;
    const key = e.key.toLowerCase();
    if (e.ctrlKey || e.metaKey) {
      // Only prevent the browser default where we really handle the key, so
      // that shortcuts the browser keeps for itself still work.
      if (key === 'z') {
        e.preventDefault();
        if (e.shiftKey) redo();
        else undo();
        return;
      }
      if (key === 'y') {
        e.preventDefault();
        redo();
        return;
      }
      if (key === 's' && !e.shiftKey) {
        e.preventDefault();
        void saveDocument();
        return;
      }
      if (key === 'o' && !e.shiftKey) {
        e.preventDefault();
        void openDocument();
        return;
      }
      if (key === 'b' && !e.shiftKey) {
        e.preventDefault();
        tapTool('brush');
        return;
      }
      if (key === 'e' && !e.shiftKey) {
        e.preventDefault();
        tapTool('eraser');
        return;
      }
      return;
    }
    if (e.shiftKey) return;
    if (key === 'b') {
      e.preventDefault();
      tapTool('brush');
    } else if (key === 'e') {
      e.preventDefault();
      tapTool('eraser');
    }
  }

  function onWindowPointerDown(e: PointerEvent): void {
    if (menu === null) return;
    const t = e.target as HTMLElement | null;
    if (t && (t.closest('.menu') || t.closest('[data-menu-toggle]'))) return;
    menu = null;
  }

  // ---- Zoom --------------------------------------------------------------

  function zoomBy(factor: number): void {
    if (!editor) return;
    const x = stage ? stage.clientWidth / 2 : 0;
    const y = stage ? stage.clientHeight / 2 : 0;
    editor.zoomTo(editorState.zoom * factor, x, y);
  }

  function zoomTo(percent: number): void {
    if (!editor) return;
    const x = stage ? stage.clientWidth / 2 : 0;
    const y = stage ? stage.clientHeight / 2 : 0;
    editor.zoomTo(percent / 100, x, y);
  }

  // ---- Settings ----------------------------------------------------------

  function setLeftHanded(on: boolean): void {
    leftHanded = on;
    storeLeftHanded(on);
  }

  async function copyPenLog(): Promise<void> {
    menu = null;
    try {
      await navigator.clipboard.writeText(editor?.inputLog ?? '');
      showToast('Pen log copied. Paste it where it is needed.');
    } catch {
      showToast('The pen log could not be copied.');
    }
  }

  function setTouchDrawing(on: boolean): void {
    editor?.setTouchDrawing(on);
    editorState = { ...editorState, touchDrawing: on };
  }

  // ---- Colour helpers ----------------------------------------------------

  function solidHex(c: Color): string {
    return toHex({ ...toRgba(c), a: 255 });
  }

  function rgbaText(c: Color): string {
    const v = toRgba(c);
    return `rgb(${v.r}, ${v.g}, ${v.b}), ${colorAlphaPercent(c)}% opacity`;
  }

  function colorAlphaPercent(c: Color): number {
    return Math.round(Math.min(1, Math.max(0, c.a)) * 100);
  }

  function alpha255(percent: number): number {
    return Math.round((Math.min(100, Math.max(0, percent)) / 100) * 255);
  }

  function swatchStyle(c: Color): string {
    if (c.a === 0) return '';
    if (c.a < 1) return `--swatch: ${cssRgba(toRgba(c))};`;
    const rgba = toRgba(c);
    return `--swatch: rgb(${rgba.r}, ${rgba.g}, ${rgba.b});`;
  }

  function isSwatchSelected(c: Color): boolean {
    return sameColor(activeColor, c);
  }

  function selectSwatch(c: Color): void {
    setBrushColor(toRgba(c));
  }

  function onBrushColor(e: Event): void {
    const value = parseHex((e.currentTarget as HTMLInputElement).value);
    if (!value) return;
    setBrushColor({ ...activeRgba, ...value });
  }

  function onDocColor(which: DocColor, e: Event): void {
    const value = parseHex((e.currentTarget as HTMLInputElement).value);
    if (!value) return;
    const current =
      which === 'page' ? toRgba(doc.background.color) : which === 'pattern' ? toRgba(doc.background.pattern_color) : toRgba(doc.format.border_color);
    setFormatColor(which, { ...current, ...value });
  }

  function docColor(which: DocColor): Color {
    return which === 'page' ? doc.background.color : which === 'pattern' ? doc.background.pattern_color : doc.format.border_color;
  }

  function onAlpha(which: 'stroke' | DocColor, e: Event): void {
    const percent = Number((e.currentTarget as HTMLInputElement).value);
    if (which === 'stroke') setBrushColor({ ...activeRgba, a: alpha255(percent) });
    else {
      const current = toRgba(docColor(which));
      setFormatColor(which, { ...current, a: alpha255(percent) });
    }
  }

  // ---- Label helpers -----------------------------------------------------

  function zoomLabel(): string {
    return `Zoom ${zoomText}, back to 100%`;
  }
</script>

<div class="app chrome" data-testid="app">
  <div
    class="stage"
    bind:this={stage}
    data-testid="stage" data-ready={editor !== null}
    role="application"
    aria-label="Drawing area"
    style="touch-action: none"
  ></div>

  {#if !editor && !startupError}
    <div class="loading" role="status" aria-live="polite">
      <div class="loading-card">
        <div class="spinner" aria-hidden="true"></div>
        <h1>Rnote</h1>
        <p>Starting the drawing engine…</p>
      </div>
    </div>
  {/if}
  {#if !editor && startupError}
    <div class="loading" role="alert">
      <div class="loading-card">
        <h1>Rnote</h1>
        <p class="loading-error">{startupError}</p>
      </div>
    </div>
  {/if}

  <div class="topbar start" data-testid="topbar-start">
    <button
      class="icon-btn"
      type="button"
      aria-haspopup="menu"
      aria-expanded={menu === 'file'}
      aria-label="File menu"
      title="File"
      data-testid="file-menu-toggle"
      data-menu-toggle
      onclick={() => toggleMenu('file')}
    >
      <Icon name="file" />
    </button>
    <span class="file-name" title={fileName} data-testid="file-name">{fileName}</span>
  </div>

  <div class="topbar end" data-testid="topbar-end">
    <button class="icon-btn" type="button" aria-label="Zoom out" title="Zoom out" data-testid="zoom-out" onclick={() => zoomBy(1 / 1.25)} disabled={!editor}>
      <Icon name="minus" />
    </button>
    <button class="zoom-label" type="button" aria-label={zoomLabel()} title="Back to 100%" data-testid="zoom-level" onclick={() => zoomTo(100)}>
      {zoomText}
    </button>
    <button class="icon-btn" type="button" aria-label="Zoom in" title="Zoom in" data-testid="zoom-in" onclick={() => zoomBy(1.25)} disabled={!editor}>
      <Icon name="plus" />
    </button>
    <button class="icon-btn" type="button" aria-label="Page settings" title="Page settings" data-testid="page-toggle" aria-pressed={panel === 'page'} onclick={() => togglePanel('page')}>
      <Icon name="page" />
    </button>
  </div>

  {#if menu === 'file'}
    <nav class="menu {side}" aria-label="File" data-testid="file-menu">
      <button type="button" data-testid="file-new" onclick={newDocument}>
        <Icon name="new" /><span>New note</span>
      </button>
      <button type="button" data-testid="file-open" onclick={() => void openDocument()}>
        <Icon name="open" /><span>Open…</span><span class="shortcut">Ctrl O</span>
      </button>
      <button type="button" data-testid="file-save" onclick={() => void saveDocument()}>
        <Icon name="save" /><span>Save</span><span class="shortcut">Ctrl S</span>
      </button>
      <div class="menu-sep" role="separator"></div>
      <label class="menu-item" for="left-handed">
        <input id="left-handed" data-testid="left-handed" type="checkbox" checked={leftHanded} onchange={(e) => setLeftHanded((e.currentTarget as HTMLInputElement).checked)} />
        <span>Left-handed layout</span>
      </label>
      <label class="menu-item" for="touch-drawing">
        <input id="touch-drawing" data-testid="touch-drawing" type="checkbox" checked={editorState.touchDrawing} onchange={(e) => setTouchDrawing((e.currentTarget as HTMLInputElement).checked)} />
        <span>Draw with a finger</span>
      </label>
      <div class="menu-sep" role="separator"></div>
      <button class="menu-item" type="button" data-testid="copy-pen-log" onclick={() => void copyPenLog()}>
        Copy pen log
      </button>
      <a class="menu-item" href="/probe.html" data-testid="probe-link" target="_blank" rel="noopener">
        <Icon name="probe" /><span>Tablet test page</span>
      </a>
    </nav>
  {/if}

  <div class="toolbar {toolbarPlacement}" role="toolbar" aria-label="Drawing tools" data-testid="toolbar">
    <button class="icon-btn" bind:this={brushTool} type="button" aria-label="Brush" aria-pressed={editorState.tool === 'brush'} data-testid="tool-brush" onclick={() => tapTool('brush')}>
      <Icon name="brush" />
    </button>
    <button class="icon-btn" type="button" aria-label="Eraser" aria-pressed={editorState.tool === 'eraser'} data-testid="tool-eraser" onclick={() => tapTool('eraser')}>
      <Icon name="eraser" />
    </button>
    <span class="sep" aria-hidden="true"></span>
    <button class="icon-btn" type="button" aria-label="Undo" title="Undo (Ctrl+Z)" data-testid="undo" onclick={undo} disabled={!editor || !editorState.canUndo}>
      <Icon name="undo" />
    </button>
    <button class="icon-btn" type="button" aria-label="Redo" title="Redo (Ctrl+Shift+Z)" data-testid="redo" onclick={redo} disabled={!editor || !editorState.canRedo}>
      <Icon name="redo" />
    </button>
  </div>

  {#if panel === 'brush' || panel === 'eraser'}
    <aside class="sidebar {side} {narrow ? 'sheet' : ''}" bind:this={sidebarEl} tabindex="-1" aria-label={panel === 'eraser' ? 'Eraser options' : 'Brush options'} data-testid="sidebar">
      <div class="sidebar-head">
        <h2>{panel === 'eraser' ? 'Eraser' : `${STYLE_LABELS[brush.style]} brush`}</h2>
        <button class="icon-btn" type="button" aria-label="Close panel" onclick={closePanel}>
          <Icon name="close" />
        </button>
      </div>
      <div class="sidebar-body">
        {#if panel === 'brush'}
          <div class="panel-section">
            <h3 class="panel-title">Style</h3>
            <div class="chips" role="group" aria-label="Brush style">
              {#each STYLES as style (style)}
                <button class="chip" type="button" aria-pressed={brush.style === style} data-testid="style-{style}" onclick={() => setBrushStyle(style)}>
                  {STYLE_LABELS[style]}
                </button>
              {/each}
            </div>
            <p class="muted hint">{STYLE_HINTS[brush.style]}</p>
          </div>

          <div class="panel-section">
            <h3 class="panel-title">Width</h3>
            <div class="chips" role="group" aria-label="Quick widths">
              {#each QUICK_WIDTHS as quick (quick.value)}
                <button class="chip" type="button" aria-pressed={Math.abs(activeWidth - quick.value) < 0.01} data-testid="width-quick-{quick.value}" onclick={() => setBrushWidth(quick.value)}>
                  {quick.label}
                </button>
              {/each}
            </div>
            <div class="field-row hint-row">
              <label class="field-label" for="brush-width">Exact width, px</label>
              <input
                id="brush-width"
                class="input input-num"
                type="text"
                inputmode="decimal"
                autocomplete="off"
                bind:value={brushWidthText}
                data-testid="brush-width-input"
                onchange={commitBrushWidth}
                onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); commitBrushWidth(); } }}
              />
            </div>
          </div>

          <div class="panel-section">
            <h3 class="panel-title">Pressure</h3>
            <div class="chips" role="group" aria-label="Pressure curve">
              {#each CURVES as curve (curve)}
                <button class="chip" type="button" aria-pressed={activeOptions.pressure_curve === curve} data-testid="curve-{curve}" onclick={() => setCurve(curve)}>
                  {CURVE_LABELS[curve]}
                </button>
              {/each}
            </div>
            <p class="muted hint">{CURVE_HINTS[activeOptions.pressure_curve]}</p>
          </div>

          <div class="panel-section">
            <h3 class="panel-title">Line shape</h3>
            <div class="chips" role="group" aria-label="Line shape">
              {#each BUILDERS as builder (builder)}
                <button class="chip" type="button" aria-pressed={brush.builder_type === builder} data-testid="builder-{builder}" onclick={() => setBuilder(builder)}>
                  {BUILDER_LABELS[builder]}
                </button>
              {/each}
            </div>
            <p class="muted hint">{BUILDER_HINTS[brush.builder_type]}</p>
          </div>

          {#if brush.style === 'textured'}
            <div class="panel-section">
              <h3 class="panel-title">Texture</h3>
              <div class="chips" role="group" aria-label="Texture">
                <button class="chip" type="button" aria-pressed={brush.texture === 'dots'} data-testid="texture-dots" onclick={() => setTexture('dots')}>
                  Dots
                </button>
                <button class="chip" type="button" aria-pressed={brush.texture === 'bristles'} data-testid="texture-bristles" onclick={() => setTexture('bristles')}>
                  Bristles
                </button>
              </div>
              <p class="muted hint">{brush.texture === 'bristles' ? 'Pressed bristles, good for sketching and shading' : 'Scattered dots, the desktop Rnote look'}</p>
            </div>
            <div class="panel-section">
              <h3 class="panel-title">Density <span class="value" data-testid="density-value">{brush.textured_options.density}</span></h3>
              <input
                class="range"
                type="range"
                min="0.1"
                max="100"
                step="0.1"
                value={brush.textured_options.density}
                aria-label="Density"
                data-testid="density-range"
                oninput={(e) => setDensity(Number((e.currentTarget as HTMLInputElement).value))}
                disabled={brush.texture !== 'dots'}
              />
              {#if brush.texture !== 'dots'}
                <p class="muted hint">The density only affects the dots texture.</p>
              {/if}
            </div>
          {/if}

          <div class="panel-section">
            <h3 class="panel-title">Colour</h3>
            <div class="color-row">
              <span class="color-preview" style="--preview: {cssRgba(activeRgba)}" aria-hidden="true"></span>
              <span class="muted mono" data-testid="current-color-text">{rgbaText(activeColor)}</span>
            </div>
            <div class="swatches" role="group" aria-label="Quick colours">
              {#each SWATCHES as swatch (swatch.name)}
                <button
                  class="swatch {swatch.color.a === 0 ? 'transparent' : ''}"
                  type="button"
                  style={swatchStyle(swatch.color)}
                  aria-label="{swatch.name} colour"
                  aria-pressed={isSwatchSelected(swatch.color)}
                  data-testid="swatch-{swatch.name.toLowerCase().replace(' ', '-')}"
                  onclick={() => selectSwatch(swatch.color)}
                ></button>
              {/each}
            </div>
            <div class="field-row hint-row">
              <label class="field-label" for="brush-color">Custom colour</label>
              <input id="brush-color" class="color-input" type="color" value={solidHex(activeColor)} data-testid="brush-color-input" oninput={onBrushColor} />
            </div>
            <div class="field-row hint-row">
              <label class="field-label" for="brush-alpha">Opacity <span data-testid="brush-alpha-value">{colorAlphaPercent(activeColor)}%</span></label>
              <input id="brush-alpha" class="range" type="range" min="0" max="100" step="1" value={colorAlphaPercent(activeColor)} data-testid="brush-alpha-range" oninput={(e) => onAlpha('stroke', e)} />
            </div>
            <p class="muted hint">Colours are remembered for each brush style separately.</p>
          </div>
        {/if}

        {#if panel === 'eraser'}
          <div class="panel-section">
            <h3 class="panel-title">Width</h3>
            <div class="chips" role="group" aria-label="Quick widths">
              {#each ERASER_QUICK as quick (quick.value)}
                <button class="chip" type="button" aria-pressed={eraser.width === quick.value} data-testid="eraser-quick-{quick.value}" onclick={() => setEraserWidth(quick.value)}>
                  {quick.label}
                </button>
              {/each}
            </div>
            <div class="field-row hint-row">
              <label class="field-label" for="eraser-width">Exact width, px</label>
              <input
                id="eraser-width"
                class="input input-num"
                type="text"
                inputmode="numeric"
                autocomplete="off"
                bind:value={eraserWidthText}
                data-testid="eraser-width-input"
                onchange={commitEraserWidth}
                onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); commitEraserWidth(); } }}
              />
            </div>
          </div>
          <div class="panel-section">
            <h3 class="panel-title">Erase</h3>
            <div class="chips" role="group" aria-label="Erase mode">
              <button class="chip" type="button" aria-pressed={eraser.style === 'trash_colliding_strokes'} data-testid="eraser-mode-whole" onclick={() => setEraserStyle('trash_colliding_strokes')}>
                Whole strokes
              </button>
              <button class="chip" type="button" aria-pressed={eraser.style === 'split_colliding_strokes'} data-testid="eraser-mode-split" onclick={() => setEraserStyle('split_colliding_strokes')}>
                Split strokes
              </button>
            </div>
            <p class="muted hint">
              {eraser.style === 'trash_colliding_strokes' ? 'A stroke is removed as soon as the eraser touches it.' : 'The eraser cuts through a stroke and keeps both parts.'}
            </p>
          </div>
        {/if}
      </div>
    </aside>
  {/if}

  {#if panel === 'page'}
    <aside class="sidebar {side} {narrow ? 'sheet' : ''}" bind:this={sidebarEl} tabindex="-1" aria-label="Page settings" data-testid="sidebar">
      <div class="sidebar-head">
        <h2>Page</h2>
        <button class="icon-btn" type="button" aria-label="Close panel" onclick={closePanel}>
          <Icon name="close" />
        </button>
      </div>
      <div class="sidebar-body">
        <div class="panel-section">
          <h3 class="panel-title">Format</h3>
          <div class="chips" role="group" aria-label="Page format">
            {#each PRESETS as p (p.id)}
              <button class="chip" type="button" aria-pressed={preset === p.id} data-testid="format-{p.id}" onclick={() => applyPreset(p.id)}>
                {p.label}
              </button>
            {/each}
          </div>
          <div class="chips hint-row" role="group" aria-label="Orientation">
            <button class="chip" type="button" aria-pressed={orientation === 'portrait'} data-testid="orientation-portrait" onclick={() => setOrientation('portrait')}>
              Portrait
            </button>
            <button class="chip" type="button" aria-pressed={orientation === 'landscape'} data-testid="orientation-landscape" onclick={() => setOrientation('landscape')}>
              Landscape
            </button>
          </div>
        </div>

        <div class="panel-section">
          <div class="field-row">
            <div class="field">
              <label class="field-label" for="page-width">Width, px</label>
              <input id="page-width" class="input input-num" type="text" inputmode="numeric" autocomplete="off" bind:value={pageWidthText} data-testid="page-width-input" onchange={() => setPageNumber('width')} onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); setPageNumber('width'); } }} />
            </div>
            <div class="field">
              <label class="field-label" for="page-height">Height, px</label>
              <input id="page-height" class="input input-num" type="text" inputmode="numeric" autocomplete="off" bind:value={pageHeightText} data-testid="page-height-input" onchange={() => setPageNumber('height')} onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); setPageNumber('height'); } }} />
            </div>
            <div class="field">
              <label class="field-label" for="page-dpi">Dots per inch</label>
              <input id="page-dpi" class="input input-num" type="text" inputmode="numeric" autocomplete="off" bind:value={pageDpiText} data-testid="page-dpi-input" onchange={() => setPageNumber('dpi')} onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); setPageNumber('dpi'); } }} />
            </div>
          </div>
        </div>

        <div class="panel-section">
          <h3 class="panel-title">Layout</h3>
          <div class="chips" role="group" aria-label="Layout">
            {#each LAYOUT_OPTIONS as option (option.value)}
              <button class="chip" type="button" aria-pressed={doc.layout === option.value} data-testid="layout-{option.value}" onclick={() => setLayout(option.value)}>
                {option.label}
              </button>
            {/each}
          </div>
        </div>

        <div class="panel-section">
          <h3 class="panel-title">Page look</h3>
          <div class="field-row">
            <label class="field-label" for="page-color">Page colour</label>
            <input id="page-color" class="color-input" type="color" value={solidHex(doc.background.color)} data-testid="page-color-input" oninput={(e) => onDocColor('page', e)} />
          </div>
          <div class="field-row hint-row">
            <span class="field-label">Quick page colours</span>
            <span class="swatch-row">
              {#each PAGE_SWATCHES as s (s.name)}
                <button class="swatch small" type="button" style={swatchStyle(s.color)} aria-label="Page {s.name.toLowerCase()}" aria-pressed={sameColor(doc.background.color, { ...s.color, a: doc.background.color.a })} data-testid="page-swatch-{s.name.toLowerCase()}" onclick={() => setFormatColor('page', toRgba({ ...s.color, a: doc.background.color.a }))}></button>
              {/each}
            </span>
          </div>
          <div class="field-row hint-row">
            <label class="field-label" for="page-alpha">Page opacity {colorAlphaPercent(doc.background.color)}%</label>
            <input id="page-alpha" class="range" type="range" min="0" max="100" step="1" value={colorAlphaPercent(doc.background.color)} data-testid="page-alpha-range" oninput={(e) => onAlpha('page', e)} />
          </div>
        </div>

        <div class="panel-section">
          <h3 class="panel-title">Pattern</h3>
          <div class="chips" role="group" aria-label="Pattern">
            {#each PATTERN_OPTIONS as option (option.value)}
              <button class="chip" type="button" aria-pressed={doc.background.pattern === option.value} data-testid="pattern-{option.value}" onclick={() => setPattern(option.value)}>
                {option.label}
              </button>
            {/each}
          </div>
          {#if doc.background.pattern !== 'none'}
            <div class="field-row hint-row">
              {#if patternNeedsWidth}
                <div class="field">
                  <span class="field-label">Spacing across, px</span>
                  <input class="input input-num" type="number" min="1" max="128" step="1" value={doc.background.pattern_size[0]} data-testid="pattern-width-input" onchange={(e) => setPatternSize(0, Number((e.currentTarget as HTMLInputElement).value))} />
                </div>
              {/if}
              <div class="field">
                <span class="field-label">{doc.background.pattern === 'lines' ? 'Line spacing, px' : doc.background.pattern === 'grid' || doc.background.pattern === 'dots' ? 'Spacing down, px' : 'Pattern size, px'}</span>
                <input class="input input-num" type="number" min="1" max="128" step="1" value={doc.background.pattern_size[1]} data-testid="pattern-height-input" onchange={(e) => setPatternSize(1, Number((e.currentTarget as HTMLInputElement).value))} />
              </div>
            </div>
            <div class="field-row hint-row">
              <label class="field-label" for="pattern-width-slider">Line thickness <span class="value" data-testid="pattern-width-value">{doc.background.pattern_width ?? 1}×</span></label>
              <input
                id="pattern-width-slider"
                class="range"
                type="range"
                min="0.25"
                max="4"
                step="0.25"
                value={doc.background.pattern_width ?? 1}
                data-testid="pattern-thickness-range"
                oninput={(e) => setPatternWidth(Number((e.currentTarget as HTMLInputElement).value))}
              />
              <p class="muted hint">Thicker lines are easier to see on a big screen.</p>
            </div>
            <div class="field-row hint-row">
              <span class="field-label">Exact thickness, 0.25 to 4</span>
              <input
                class="input input-num"
                type="text"
                inputmode="decimal"
                autocomplete="off"
                bind:value={patternWidthText}
                data-testid="pattern-thickness-input"
                onchange={commitPatternWidth}
                onkeydown={(e) => { if (e.key === 'Enter') { e.preventDefault(); commitPatternWidth(); } }}
              />
            </div>
            <div class="field-row hint-row">
              <label class="field-label" for="pattern-color">Pattern colour</label>
              <input id="pattern-color" class="color-input" type="color" value={solidHex(doc.background.pattern_color)} data-testid="pattern-color-input" oninput={(e) => onDocColor('pattern', e)} />
            </div>
            <div class="field-row hint-row">
              <span class="field-label">Quick pattern colours</span>
              <span class="swatch-row">
                {#each PATTERN_SWATCHES as s (s.name)}
                  <button class="swatch small" type="button" style={swatchStyle(s.color)} aria-label="Pattern {s.name.toLowerCase()}" aria-pressed={sameColor(doc.background.pattern_color, { ...s.color, a: doc.background.pattern_color.a })} data-testid="pattern-swatch-{s.name.toLowerCase()}" onclick={() => setFormatColor('pattern', toRgba({ ...s.color, a: doc.background.pattern_color.a }))}></button>
                {/each}
              </span>
            </div>
          {/if}
        </div>

        <div class="panel-section">
          <h3 class="panel-title">Page borders</h3>
          <label class="check" for="show-borders">
            <input id="show-borders" type="checkbox" checked={doc.format.show_borders} data-testid="show-borders" onchange={(e) => setShowBorders((e.currentTarget as HTMLInputElement).checked)} />
            <span>Show page borders</span>
          </label>
          {#if doc.format.show_borders}
            <div class="field-row">
              <label class="field-label" for="border-color">Border colour</label>
              <input id="border-color" class="color-input" type="color" value={solidHex(doc.format.border_color)} data-testid="border-color-input" oninput={(e) => onDocColor('border', e)} />
            </div>
          {/if}
        </div>
      </div>
    </aside>
  {/if}

  {#if dropActive}
    <div class="drop" aria-hidden="true">
      <div class="drop-card">Drop an .rnote file here to open it</div>
    </div>
  {/if}

  {#if busy}
    <div class="busy" role="status" aria-live="assertive" data-testid="busy">
      <div class="busy-card">
        <div class="spinner" aria-hidden="true"></div>
        <span>{busy}</span>
      </div>
    </div>
  {/if}

  {#if toast}
    <div class="toast {toast.kind === 'error' ? 'error' : ''}" role={toast.kind === 'error' ? 'alert' : 'status'} data-testid="toast" data-kind={toast.kind}>
      <span>{toast.message}</span>
      {#if toast.action}
        <button type="button" onclick={() => { const a = toast?.action; if (a) a.run(); }}>{toast.action.label}</button>
      {/if}
    </div>
  {/if}

  {#if recoveryPrompt}
    {@const prompt = recoveryPrompt}
    <section class="notice" aria-labelledby="recovery-title" data-testid="recovery-offer">
      <p id="recovery-title" role="status">An unsaved note from {formatWhen(prompt.time)} was found.</p>
      <div class="notice-actions">
        <button class="text-btn" type="button" data-testid="recovery-delete" onclick={() => deleteRecovery(prompt)}>Delete</button>
        <button class="text-btn" type="button" data-testid="recovery-later" onclick={() => putOffRecovery(prompt)}>Later</button>
        <button class="text-btn primary" type="button" data-testid="recovery-restore" onclick={() => askDiscard(() => void restoreRecovery(prompt), 'Discard the current changes and open the unsaved note?')}>Open</button>
      </div>
    </section>
  {/if}

  {#if confirm}
    <div class="dialog-backdrop" role="presentation" onclick={(e) => { if (e.target === e.currentTarget) confirm = null; }}>
      <div class="dialog" bind:this={dialog} role="alertdialog" aria-modal="true" aria-labelledby="confirm-title" aria-describedby="confirm-text" data-testid="confirm-dialog">
        <h2 id="confirm-title">{confirm.title}</h2>
        <p id="confirm-text">{confirm.text}</p>
        <div class="dialog-actions">
          <button class="text-btn" type="button" data-testid="confirm-cancel" onclick={() => (confirm = null)}>{confirm.keep}</button>
          <button class="text-btn danger" type="button" data-testid="confirm-discard" onclick={() => confirm?.action()}>{confirm.discard}</button>
        </div>
      </div>
    </div>
  {/if}

  <input
    class="visually-hidden"
    bind:this={fileInput}
    type="file"
    accept=".rnote,application/octet-stream"
    tabindex="-1"
    aria-hidden="true"
    data-testid="file-input"
  />
</div>

<style>
  .visually-hidden {
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    clip-path: inset(50%);
    white-space: nowrap;
  }
</style>
