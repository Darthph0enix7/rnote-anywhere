<script lang="ts">
  // The window: connects the open notes (notes.svelte.ts) with bars, sidebar, menus and dialogs.
  import { onMount, tick, untrack } from 'svelte';
  import { readDocument, type Editor, type EngineConfig, type PenStyle } from '../editor/editor';
  import type { Color, DocumentConfig } from '../editor/background';
  import { DOC_EXPORT_DEFAULTS } from '../editor/transfer';
  import { WorkspaceStore, type NoteRef } from '../workspace';
  import AboutDialog from './AboutDialog.svelte';
  import ColorBar from './ColorBar.svelte';
  import Dialog from './Dialog.svelte';
  import EditorView from './EditorView.svelte';
  import ExportDialog from './ExportDialog.svelte';
  import Header from './Header.svelte';
  import ImportPdfDialog from './ImportPdfDialog.svelte';
  import ImportXoppDialog from './ImportXoppDialog.svelte';
  import Menu, { type MenuEntry } from './Menu.svelte';
  import Overlays from './Overlays.svelte';
  import Overview from './Overview.svelte';
  import SaveDialog from './SaveDialog.svelte';
  import SettingsBar from './SettingsBar.svelte';
  import ShortcutsDialog from './ShortcutsDialog.svelte';
  import Sidebar from './Sidebar.svelte';
  import TabBar from './TabBar.svelte';
  import Toolbar from './Toolbar.svelte';
  import { cursorValue } from './cursors';
  import { hasOpenPicker, openWithPicker, pickWithInput, readPicked, type OpenedFile } from './files';
  import { Notes, type Note, type UnsavedNote } from './notes.svelte';
  import { sameColor } from './palette';
  import { errorText, IS_MAC, isTextEntry, keyHint } from './platform';
  import { loadPens, savePens } from './remembered';
  import { initUi, setPalette, setPref, setTheme, stopUi, toast, toggleFocusMode, ui } from './state.svelte';
  import type { TextFormat, SelectionAction } from './textformat';
  import { printPdf, saveExportedFile, exportBaseName, transferErrorText } from './transfer-ui';

  type DialogState =
    | { kind: 'shortcuts' | 'about' }
    | { kind: 'confirm'; title: string; text: string; keep: string; discard: string; onDiscard: () => void; onSave?: () => void }
    | { kind: 'save'; note: Note; then?: () => void }
    | { kind: 'conflict'; note: Note }
    | { kind: 'import-pdf' | 'import-xopp'; note: Note; file: OpenedFile }
    | { kind: 'export'; which: 'document' | 'pages' | 'selection' };

  const TOOLS: PenStyle[] = ['brush', 'shaper', 'typewriter', 'eraser', 'selector', 'tools'];
  const IMPORT_TYPES = '.rnote,.pdf,.xopp,.svg,.png,.jpg,.jpeg,.txt';
  /** A file dragged out of the notebook, as a NoteRef in JSON. */
  const NOTE_MIME = 'application/x-rnote-note';
  const TABS_KEY = 'rnote.open-notes';
  const FIRST_NOTEBOOK_KEY = 'rnote.first-notebook';
  const CHECK_FILES_MS = 30_000;
  /** A right click that moved further than this used a tool instead. */
  const CLICK_PX = 5;

  let store = $state.raw<WorkspaceStore | null>(null);
  let workspaceNames = $state.raw(new Map<string, string>());
  let dialog = $state.raw<DialogState | null>(null);
  let menu = $state.raw<{ kind: 'canvas' | 'app' | 'tab' | 'context'; x: number; y: number; id?: number; anchor?: number } | null>(null);
  let overviewOpen = $state(false);
  /** The position of the page area of the active note when the overview opens: the page shrinks from there into its card. */
  let overviewStage = $state.raw<{ left: number; top: number; width: number; height: number } | null>(null);
  let overviewMounted = $state(false);
  /** The parts of the window below the overview: covered by it, and inert while it is open. */
  let belowOverview = $state<HTMLDivElement | null>(null);
  let busy = $state('');
  let dropping = $state(false);
  let fonts = $state.raw<string[]>([]);
  let unsaved = $state.raw<UnsavedNote | null>(null);
  let fileInput: HTMLInputElement;
  /** Pen settings for new notes. */
  let pens: EngineConfig | null = loadPens();

  const notes = new Notes({
    read: readDocument,
    store: () => store,
    autosave: () => ({ enabled: ui.prefs.v.autosave, intervalMs: ui.prefs.v.autosaveIntervalSecs * 1000 }),
    message: (text, kind) => toast(text, kind),
    changed: () => rememberTabs(),
  });

  const note = $derived(notes.active);
  const editor = $derived(note?.editor ?? null);
  const config = $derived(note?.config ?? null);
  const tool = $derived(note?.state?.tool ?? 'brush');
  const showBars = $derived(!ui.prefs.v.focusMode);
  const fixedSize = $derived(ui.document.v?.layout === 'fixed_size');
  const folder = $derived.by(() => {
    if (!note?.ref) return note?.fileName ? 'File on this computer' : 'Draft';
    return [workspaceNames.get(note.ref.workspace) ?? '', ...note.ref.segments].join(' / ');
  });

  // Keep what other components read up to date

  $effect(() => {
    ui.config.v = config;
    if (!config) return;
    pens = config;
    const timer = setTimeout(() => savePens(config), 500);
    return () => clearTimeout(timer);
  });

  $effect(() => {
    void note?.state;
    const next = editor?.documentConfig ?? null;
    untrack(() => {
      if (JSON.stringify(next) !== JSON.stringify(ui.document.v)) ui.document.v = next;
    });
  });

  $effect(() => {
    const { touchDrawing, blockPinchZoom, inertialScrolling, respectBorders } = ui.prefs.v;
    for (const { editor } of notes.list) {
      editor?.setTouchDrawing(touchDrawing);
      editor?.setView({ blockPinchZoom, inertia: inertialScrolling, respectBorders });
    }
  });

  // Visual debugging is a property of every open note, as on desktop; turning
  // Developer Mode off turns it off as well.
  $effect(() => {
    const on = ui.developer.v && ui.visualDebug.v;
    void notes.list.length;
    for (const { editor } of notes.list) {
      if (editor && editor.visualDebug !== on) editor.visualDebug = on;
    }
  });

  // The overview (Overview.svelte) takes the pictures of the notes itself, the
  // active one first and the rest over the following frames. Here only the
  // place of the page is read when it opens, so that the page shrinks from its
  // place in the window into its card.
  $effect(() => {
    if (!overviewOpen) return;
    const stage = activeStage();
    overviewStage = stage ? { left: stage.left, top: stage.top, width: stage.width, height: stage.height } : null;
    // Everything below the overview stays mounted and is inert while it is open:
    // keyboard focus and screen readers stay in the overview.
    untrack(() => {
      overviewMounted = true;
      if (belowOverview) belowOverview.inert = true;
    });
    return () => {
      if (belowOverview) belowOverview.inert = false;
    };
  });

  $effect(() => {
    document.title = `${note?.dirty ? '• ' : ''}${note?.title ?? 'Rnote'} - Rnote`;
  });

  $effect(() => {
    const { regularCursor, drawingCursor, showDrawingCursor } = ui.prefs.v;
    const { style } = document.documentElement;
    style.setProperty('--cursor-regular', cursorValue(regularCursor));
    style.setProperty('--cursor-drawing', cursorValue(showDrawingCursor ? drawingCursor : 'invisible'));
  });

  // The pads show the colours of the current pen
  $effect(() => {
    if (!config) return;
    const { brush_config: b, shaper_config: s, typewriter_config: t } = config.pens_config;
    const shape = s.style === 'rough' ? s.rough_options : s.smooth_options;
    let stroke: Color | null | undefined;
    let fill: Color | null | undefined;
    if (tool === 'brush') stroke = b[`${b.style}_options`].stroke_color;
    else if (tool === 'shaper') [stroke, fill] = [shape.stroke_color, shape.fill_color];
    else if (tool === 'typewriter') stroke = t.text_style.color;
    untrack(() => {
      const p = ui.palette.v;
      const next = { ...p, stroke: stroke ?? p.stroke, fill: fill ?? p.fill };
      if (!sameColor(next.stroke, p.stroke) || !sameColor(next.fill, p.fill)) setPalette(next);
    });
  });

  // Conflicts need a decision as soon as nothing else is open
  $effect(() => {
    if (note?.conflict && dialog === null) dialog = { kind: 'conflict', note };
  });

  /** Show a message that is painted before the work starts, because it can block the page. */
  async function whileBusy<T>(text: string, work: () => Promise<T>): Promise<T> {
    busy = text;
    await tick();
    await new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)));
    try {
      return await work();
    } finally {
      busy = '';
    }
  }

  // Start

  async function start(): Promise<void> {
    notes.add();
    try {
      const opened = await WorkspaceStore.open();
      await addFirstNotebook(opened);
      opened.onChange(() => {
        void readWorkspaceNames();
        scheduleFileCheck();
      });
      store = opened;
      await readWorkspaceNames();
    } catch (e) {
      toast(`Notebooks are not available. Files from the computer still work. ${errorText(e, '')}`, 'error');
    }
    await reopenTabs();
    await offerUnsaved();
    if (editor && !editor.canRecover) {
      toast('Unsaved work is not protected against crashes here. Open the app through its https address.', 'error');
    }
  }

  async function addFirstNotebook(opened: WorkspaceStore): Promise<void> {
    if (localStorage.getItem(FIRST_NOTEBOOK_KEY)) return;
    if ((await opened.listWorkspaces()).length === 0) await opened.createPrivateWorkspace({ name: 'My Notes' });
    localStorage.setItem(FIRST_NOTEBOOK_KEY, 'done');
  }

  async function readWorkspaceNames(): Promise<void> {
    const list = (await store?.listWorkspaces().catch(() => null)) ?? [];
    workspaceNames = new Map(list.map((w) => [w.id, w.name]));
  }

  // The open notes of this window come back after a reload, and after a restart if it was the last

  let restoring = true;
  function rememberTabs(): void {
    if (restoring) return;
    const text = JSON.stringify({ refs: notes.list.flatMap((n) => n.ref ?? []), active: notes.active?.ref ?? null });
    sessionStorage.setItem(TABS_KEY, text);
    localStorage.setItem(TABS_KEY, text);
  }

  async function reopenTabs(): Promise<void> {
    try {
      const own = sessionStorage.getItem(TABS_KEY);
      const text = own ?? localStorage.getItem(TABS_KEY);
      const { refs, active } = JSON.parse(text ?? '{"refs":[],"active":null}') as { refs: NoteRef[]; active: NoteRef | null };
      if (refs.length === 0) return;
      await whileBusy('Opening your notes…', async () => {
        for (const ref of refs) await notes.openRef(ref, true);
      });
      const last = active && notes.findOpen(active);
      if (last) notes.activate(last.id);
    } catch (e) {
      console.warn('The notes of the last visit could not be opened.', e);
    } finally {
      restoring = false;
      rememberTabs();
    }
  }

  const putOff = new Set<string>();
  async function offerUnsaved(): Promise<void> {
    unsaved = (await notes.findUnsaved()).find(({ id }) => !putOff.has(id)) ?? null;
  }

  async function restoreUnsaved({ id }: UnsavedNote): Promise<void> {
    unsaved = null;
    if (!(await whileBusy('Opening…', () => notes.restore(id)))) putOff.add(id);
    await offerUnsaved();
  }

  function deleteUnsaved({ id, title }: UnsavedNote): void {
    dialog = {
      kind: 'confirm',
      title: 'Delete the unsaved note?',
      text: `The unsaved version of ${title} will be gone for good.`,
      keep: 'Keep it',
      discard: 'Delete',
      onDiscard: () => void notes.deleteUnsaved(id).then(offerUnsaved),
    };
  }

  let checkTimer: ReturnType<typeof setTimeout> | undefined;
  /** Later, because a note that was moved here gets its new place first. */
  function scheduleFileCheck(): void {
    clearTimeout(checkTimer);
    checkTimer = setTimeout(() => void notes.checkFiles(), 1000);
  }

  const activeStage = () => document.querySelector('[data-active="true"] [data-testid="stage"]')?.getBoundingClientRect();

  function onReady(_: Note, created: Editor): void {
    void created.fontsLoaded.then(() => (fonts = created.fontFamilies));
    created.onContextMenu((x, y) => {
      const stage = activeStage();
      if (stage) menu = { kind: 'context', x: stage.left + x, y: stage.top + y };
    });
    created.onPointerDown(() => (menu = null));
  }

  // Opening and importing

  async function openFile(file: OpenedFile): Promise<void> {
    await whileBusy(`Opening ${file.name}…`, () => notes.openFile(file.name, file.bytes, file.handle));
  }

  async function chooseFile(): Promise<void> {
    try {
      if (!hasOpenPicker()) return await importFile('.rnote');
      const result = await openWithPicker();
      if (result.status === 'ok') await openFile(result.file);
    } catch (e) {
      toast(`The file could not be opened. ${errorText(e)}`, 'error');
    }
  }

  async function importFile(accept = IMPORT_TYPES): Promise<void> {
    fileInput.accept = accept;
    const file = await pickWithInput(fileInput);
    if (file) await useFile(file);
  }

  async function useFile(file: File, at?: { x: number; y: number }): Promise<void> {
    try {
      await useBytes(await readPicked(file), at);
    } catch (e) {
      toast(`${file.name} could not be read. ${errorText(e)}`, 'error');
    }
  }

  async function useBytes(file: OpenedFile, at?: { x: number; y: number }): Promise<void> {
    const type = file.name.toLowerCase().split('.').at(-1);
    if (type === 'rnote') return openFile(file);
    if (type === 'xopp') {
      // It replaces the document, so it needs an empty note
      const target = note?.untouched ? note : notes.add();
      await target.ready;
      dialog = { kind: 'import-xopp', note: target, file };
      return;
    }
    if (!note || !editor) return;
    if (type === 'pdf') dialog = { kind: 'import-pdf', note, file };
    else if (type === 'txt') editor.insertText(new TextDecoder().decode(file.bytes));
    else if (/^(svg|png|jpe?g)$/.test(type ?? '')) {
      try {
        await editor.transfer.insertImage(file, at);
      } catch (e) {
        toast(`${file.name} could not be added. ${transferErrorText(e)}`, 'error');
      }
    } else toast(`${file.name} can not be used here. Possible are Rnote, PDF, Xournal++, SVG, PNG, JPEG and text files.`, 'error');
  }

  async function openFromNotebook(ref: NoteRef, at?: { x: number; y: number }): Promise<void> {
    if (ref.name.toLowerCase().endsWith('.rnote')) {
      await whileBusy(`Opening ${ref.name}…`, () => notes.openRef(ref));
      return;
    }
    try {
      const { bytes } = await store!.readNote(ref);
      await useBytes({ name: ref.name, bytes, handle: null }, at);
    } catch (e) {
      toast(`${ref.name} could not be read. ${errorText(e)}`, 'error');
    }
  }

  // Saving and closing

  async function save(target = note, then?: () => void): Promise<void> {
    if (!target) return;
    if (target.conflict) {
      dialog = { kind: 'conflict', note: target };
      return;
    }
    const result = await notes.save(target);
    if (result === 'needs-place') dialog = { kind: 'save', note: target, then };
    else if (result === 'saved') then?.();
  }

  async function closeNote(id: number): Promise<void> {
    if (await notes.close(id)) return;
    const target = notes.list.find((n) => n.id === id);
    if (!target) return;
    notes.activate(id);
    if (target.conflict) {
      dialog = { kind: 'conflict', note: target };
      return;
    }
    dialog = {
      kind: 'confirm',
      title: 'Save the changes?',
      text: `${target.title} has changes that are not saved.`,
      keep: 'Cancel',
      discard: 'Discard',
      onDiscard: () => void notes.discard(id),
      onSave: () => void save(target, () => void notes.close(id)),
    };
  }

  function clearDocument(): void {
    dialog = {
      kind: 'confirm',
      title: 'Clear the note?',
      text: 'Everything on the pages is removed. Undo brings it back.',
      keep: 'Cancel',
      discard: 'Clear',
      onDiscard: () => editor?.clear(),
    };
  }

  async function print(): Promise<void> {
    if (!note || !editor) return;
    const { title } = note;
    const { transfer } = editor;
    try {
      await whileBusy('Preparing to print…', async () => {
        const { files } = await transfer.exportDocument(title, DOC_EXPORT_DEFAULTS);
        await printPdf(files[0]!.bytes);
      });
    } catch (e) {
      toast(`Printing did not work. ${transferErrorText(e)}`, 'error');
    }
  }

  // Settings

  function setConfig(next: EngineConfig): void {
    if (note) notes.setConfig(note, next);
  }

  function changeConfig(change: (draft: EngineConfig) => void): void {
    if (!config) return;
    const draft = JSON.parse(JSON.stringify(config)) as EngineConfig;
    change(draft);
    setConfig(draft);
  }

  /** One colour for all pens. It is also applied to the selection or the text that is edited. */
  function setColor(which: 'stroke' | 'fill', color: Color): void {
    changeConfig(({ pens_config: p }) => {
      const { marker_options, solid_options, textured_options } = p.brush_config;
      const { smooth_options, rough_options } = p.shaper_config;
      if (which === 'stroke') {
        for (const o of [marker_options, solid_options, textured_options, smooth_options, rough_options]) o.stroke_color = color;
        p.typewriter_config.text_style.color = color;
      } else {
        for (const o of [marker_options, solid_options, smooth_options, rough_options]) Object.assign(o, { fill_color: color });
      }
    });
    if (tool === 'selector') editor?.colorSelection(which, color);
    else if (tool === 'typewriter' && which === 'stroke') editor?.setTextAttribute({ text_color: color });
  }

  function formatText(change: TextFormat): void {
    switch (change.kind) {
      case 'bold': return editor?.toggleTextAttribute({ font_weight: 700 });
      case 'italic': return editor?.toggleTextAttribute({ font_style: 'italic' });
      case 'underline': return editor?.toggleTextAttribute({ underline: true });
      case 'strikethrough': return editor?.toggleTextAttribute({ strikethrough: true });
      case 'reset': return editor?.removeTextAttributes();
      case 'align': return editor?.setTextAlignment(change.alignment);
      case 'font_size': return editor?.setTextAttribute({ font_size: change.size });
      case 'font_family': return editor?.setTextAttribute({ font_family: change.family });
    }
  }

  /** The action buttons of the selector page's settings bar (desktop: win.selection-* actions). */
  function selectionAction(action: SelectionAction): void {
    switch (action) {
      case 'select_all': return editor?.selectAll();
      case 'deselect_all': return editor?.deselectAll();
      case 'invert_color': return editor?.invertSelectionColors();
      case 'duplicate': return editor?.duplicateSelection();
      case 'delete': return editor?.deleteSelection();
    }
  }

  function setTool(next: PenStyle): void {
    editor?.setTool(next);
    ui.settingsPinned.v = false;
  }

  function changeDocument(change: (doc: DocumentConfig) => void): void {
    if (!editor) return;
    const next = editor.documentConfig;
    change(next);
    editor.documentConfig = next;
    ui.document.v = editor.documentConfig;
  }

  function toggleFullscreen(): void {
    if (document.fullscreenElement) void document.exitFullscreen();
    else document.documentElement.requestFullscreen().catch(() => toast('Fullscreen is not possible here.'));
  }

  // Menus

  function openMenu(kind: 'canvas' | 'app' | 'tab', anchor: HTMLElement | null, id?: number): void {
    if (!anchor) return;
    if (menu?.kind === kind && menu.id === id) {
      menu = null;
      return;
    }
    const { left, right, bottom } = anchor.getBoundingClientRect();
    menu = { kind, x: left, y: bottom + 8, id, anchor: (left + right) / 2 };
  }

  const clipboardEntries = (at?: { x: number; y: number }): MenuEntry[] => [
    { id: 'menu-copy', label: 'Copy', icon: 'duplicate', hint: keyHint('Ctrl', 'C'), run: () => editor?.copySelection() },
    { id: 'menu-cut', label: 'Cut', hint: keyHint('Ctrl', 'X'), run: () => editor?.copySelection(true) },
    { id: 'menu-paste', label: 'Paste', hint: keyHint('Ctrl', 'V'), run: () => void paste(at) },
  ];

  async function paste(at?: { x: number; y: number }): Promise<void> {
    try {
      await editor?.paste(at);
    } catch (e) {
      toast(`That could not be pasted. ${transferErrorText(e)}`, 'error');
    }
  }

  function menuEntries(): MenuEntry[] {
    if (menu?.kind === 'tab') {
      const { id } = menu;
      const index = notes.list.findIndex((n) => n.id === id);
      return [
        { id: 'tab-move-left', label: 'Move Left', icon: 'left', disabled: index <= 0, run: () => notes.move(id!, -1) },
        { id: 'tab-move-right', label: 'Move Right', icon: 'right', disabled: index >= notes.list.length - 1, run: () => notes.move(id!, 1) },
        { id: 'tab-close', label: 'Close', icon: 'close', run: () => void closeNote(id!) },
      ];
    }
    if (menu?.kind === 'context') {
      const stage = activeStage();
      return [
        ...clipboardEntries({ x: menu.x - (stage?.left ?? 0), y: menu.y - (stage?.top ?? 0) }),
        { id: 'sep-context', separator: true },
        { id: 'ctx-select-all', label: 'Select All', icon: 'selector', hint: keyHint('Ctrl', 'A'), run: () => editor?.selectAll() },
      ];
    }
    if (menu?.kind === 'canvas') {
      return [
        { id: 'cm-zoom', zoom: true, value: note?.state?.zoom ?? 1, onOut: () => zoomBy(1 / 1.1), onReset: () => editor?.zoomTo(1), onIn: () => zoomBy(1.1), onFit: () => editor?.zoomToPageWidth() },
        { id: 'cm-pages', pages: true, enabled: fixedSize, onRemove: () => editor?.removePage(), onAdd: () => editor?.addPage(), onResize: () => editor?.resizeToFitContent() },
        { id: 'sep-canvas-1', separator: true },
        { id: 'cm-snap', label: 'Snap Positions', hint: keyHint('Ctrl', 'Shift', 'P'), checked: config?.snap_positions ?? false, run: toggleSnap },
        { id: 'cm-borders', label: 'Respect Borders When Pasting', checked: ui.prefs.v.respectBorders, run: () => setPref('respectBorders', !ui.prefs.v.respectBorders) },
        { id: 'cm-sounds', label: 'Pen Sounds', checked: config?.pen_sounds ?? false, run: () => changeConfig((c) => (c.pen_sounds = !c.pen_sounds)) },
        { id: 'cm-touch', label: 'Draw With Touch Input', checked: ui.prefs.v.touchDrawing, run: () => setPref('touchDrawing', !ui.prefs.v.touchDrawing) },
        { id: 'cm-pinch', label: 'Block Pinch to Zoom', checked: ui.prefs.v.blockPinchZoom, run: () => setPref('blockPinchZoom', !ui.prefs.v.blockPinchZoom) },
        { id: 'sep-canvas-2', separator: true },
        { id: 'cm-origin', label: 'Return to Origin Page', run: () => editor?.returnToOrigin() },
        { id: 'cm-clear', label: 'Clear Document', hint: keyHint('Ctrl', 'L'), run: clearDocument },
      ];
    }
    const { theme, leftHanded } = ui.prefs.v;
    const developer = ui.developer.v;
    return [
      { id: 'menu-layout', layout: true, right: leftHanded, fullscreen: document.fullscreenElement !== null, onSide: (right) => setPref('leftHanded', right), onFullscreen: toggleFullscreen },
      { id: 'sep-layout', separator: true },
      {
        id: 'menu-theme',
        label: 'Color Scheme',
        entries: [
          { id: 'menu-theme-system', label: 'Follow System', checked: theme === 'system', run: () => setTheme('system') },
          { id: 'menu-theme-light', label: 'Light', checked: theme === 'light', run: () => setTheme('light') },
          { id: 'menu-theme-dark', label: 'Dark', checked: theme === 'dark', run: () => setTheme('dark') },
        ],
      },
      ...(developer
        ? [{
            id: 'menu-developer',
            label: 'Developer Menu',
            entries: [
              { id: 'menu-visual-debug', label: 'Visual Debugging', checked: ui.visualDebug.v, hint: keyHint('Ctrl', 'Shift', 'V'), run: toggleVisualDebug },
              { id: 'menu-export-state', label: 'Export Engine State', run: () => exportEngineState() },
              { id: 'menu-export-config', label: 'Export Engine Config', run: () => exportEngineConfig() },
            ],
          }]
        : []),
      { id: 'menu-developer-mode', label: 'Developer Mode', checked: developer, run: toggleDeveloperMode },
      { id: 'menu-new-window', label: 'New Window', run: () => void window.open(location.href, '_blank') },
      { id: 'sep-files', separator: true },
      { id: 'menu-new', label: 'New', run: () => void notes.add() },
      // The header has no room for its button on phones
      ...(innerWidth <= 420 ? [{ id: 'menu-overview', label: 'Tab Overview', run: () => (overviewOpen = true) }] : []),
      { id: 'menu-open', label: 'Open', hint: keyHint('Ctrl', 'O'), run: () => void chooseFile() },
      { id: 'menu-save', label: 'Save', hint: keyHint('Ctrl', 'S'), run: () => void save() },
      { id: 'menu-save-as', label: 'Save As', hint: keyHint('Ctrl', 'Shift', 'S'), run: saveAs },
      { id: 'sep-transfer', separator: true },
      { id: 'menu-print', label: 'Print', hint: keyHint('Ctrl', 'P'), run: () => void print() },
      { id: 'menu-import', label: 'Import File', run: () => void importFile() },
      { id: 'menu-clipboard', label: 'Clipboard', entries: clipboardEntries() },
      {
        id: 'menu-export',
        label: 'Export…',
        entries: [
          { id: 'menu-export-doc', label: 'Export Document', run: () => (dialog = { kind: 'export', which: 'document' }) },
          { id: 'menu-export-pages', label: 'Export Document Pages', run: () => (dialog = { kind: 'export', which: 'pages' }) },
          { id: 'menu-export-sel', label: 'Export Selection', disabled: !note?.state?.selected, run: () => (dialog = { kind: 'export', which: 'selection' }) },
        ],
      },
      { id: 'sep-app', separator: true },
      { id: 'menu-settings', label: 'Settings', run: openSettings },
      { id: 'menu-shortcuts', label: 'Keyboard Shortcuts', hint: keyHint('Ctrl', '?'), run: () => (dialog = { kind: 'shortcuts' }) },
      { id: 'menu-donate', label: 'Donate 💝', run: donate },
      { id: 'menu-about', label: 'About Rnote', run: () => (dialog = { kind: 'about' }) },
    ];
  }

  function toggleSnap(): void {
    changeConfig((c) => (c.snap_positions = !c.snap_positions));
  }

  // Developer tools (desktop: appwindow menus and actions.rs:263-303)

  function donate(): void {
    // The address is the desktop's APP_DONATE_URL (meson.build:31).
    window.open('https://rnote.flxzt.net/donate/', '_blank', 'noopener,noreferrer');
  }

  function toggleDeveloperMode(): void {
    ui.developer.v = !ui.developer.v;
    // Turning Developer Mode off turns visual debugging off as well, as on desktop (appwindow/imp.rs:314).
    if (!ui.developer.v) ui.visualDebug.v = false;
  }

  function toggleVisualDebug(): void {
    if (!ui.developer.v) return;
    ui.visualDebug.v = !ui.visualDebug.v;
  }

  /** The file stem desktop uses for the debug exports: the note's name and a suffix. */
  function debugExportName(suffix: string): string {
    return exportBaseName(note?.title ?? 'New Document') + suffix;
  }

  function exportEngineState(): void {
    if (!note) return;
    const state = {
      engine_config: note.config,
      document: note.editor?.documentConfig ?? null,
      camera: { zoom: note.state?.zoom ?? 1 },
      penholder: { style: note.state?.tool ?? null },
      editor_state: note.state,
    };
    const text = JSON.stringify(state, null, 2);
    saveExportedFile({ bytes: new TextEncoder().encode(text), mimeType: 'application/json', extension: 'json' }, debugExportName(' - engine state.json'));
  }

  function exportEngineConfig(): void {
    if (!note) return;
    const config = note.config ?? note.editor?.config ?? null;
    if (!config) return;
    const text = JSON.stringify(config, null, 2);
    saveExportedFile({ bytes: new TextEncoder().encode(text), mimeType: 'application/json', extension: 'json' }, debugExportName(' - engine config.json'));
  }

  function saveAs(): void {
    if (note) dialog = { kind: 'save', note };
  }

  function openSettings(): void {
    setPref('sidebarPage', 'settings');
    setPref('sidebar', true);
  }

  // Keyboard

  /** Returns whether the key was used. Everything else stays with the browser. */
  function shortcut(e: KeyboardEvent): boolean {
    const key = e.key.toLowerCase();
    const typing = note?.state?.typing ?? false;
    if (e.shiftKey) {
      if (key === 'z') return (editor?.redo(), true);
      if (key === 's') return (saveAs(), true);
      if (key === 'o') return ((overviewOpen = !overviewOpen), true);
      if (key === 'p') return (toggleSnap(), true);
      if (key === 'a' && fixedSize) return (editor?.addPage(), true);
      if (key === 'r' && fixedSize) return (editor?.removePage(), true);
      // Visual debugging, like desktop's devel shortcut (actions.rs:1148-1149). Browsers use
      // Ctrl+Shift+V to paste as plain text, so it only takes the key in Developer Mode.
      if (key === 'v' && ui.developer.v) return (toggleVisualDebug(), true);
    } else {
      if (key === 'z') return (editor?.undo(), true);
      if (key === 'y') return (editor?.redo(), true);
      if (key === 's') return (void save(), true);
      if (key === 'o') return (void chooseFile(), true);
      if (key === 'p') return (void print(), true);
      if (key === 'n') return (notes.add(), true);
      if (key === '-') return (zoomBy(1 / 1.1), true);
      if (key === '0') return (editor?.zoomTo(1), true);
      if (!typing && key === 'a') return (editor?.selectAll(), true);
      if (!typing && key === 'd') return (editor?.duplicateSelection(), true);
      const next = TOOLS[Number(key) - 1];
      if (next) return (setTool(next), true);
    }
    if (key === '?') return ((dialog = { kind: 'shortcuts' }), true);
    if (key === '+' || key === '=') return (zoomBy(1.1), true);
    return false;
  }

  function onKeyDown(e: KeyboardEvent): void {
    if (e.key === 'Escape') {
      // The overview handles its own Escape (the search field.first, then closing); this is the fallback
      if (overviewOpen) return;
      if (dialog) closeDialog();
      else if (menu) menu = null;
      else if (!ui.escape()) editor?.keyDown(e);
      return;
    }
    const target = e.target as HTMLElement | null;
    const onPage = target?.dataset?.['canvasText'] !== undefined;
    // Other components open dialogs too, for example for colours
    const dialogOpen = dialog !== null || document.querySelector('[data-dialog]') !== null;
    if (dialogOpen || overviewOpen || busy || (isTextEntry(target) && !onPage)) return;
    if ((IS_MAC ? e.metaKey : e.ctrlKey) && !e.altKey && shortcut(e)) {
      e.preventDefault();
      return;
    }
    if (e.key === 'F9') openMenu('canvas', document.querySelector('[data-testid="canvas-menu-toggle"]'));
    else if (e.key === 'F10') openMenu('app', document.querySelector('[data-testid="app-menu-toggle"]'));
    else if (e.key === 'F11') toggleFullscreen();
    else {
      // Text arrives through the hidden field, and these keys belong to a focused button
      const plain = !e.ctrlKey && !e.metaKey;
      if (onPage && plain) return;
      if (plain && /^(Enter| |Tab)$/.test(e.key) && target?.closest('button, a, summary, [role="button"], [role="menuitem"]')) return;
      if (!editor?.keyDown(e)) return;
    }
    e.preventDefault();
  }

  function zoomBy(factor: number): void {
    if (editor) editor.zoomTo(editor.state.zoom * factor);
  }

  /** Close the dialog, then act. The action is passed in, because the open dialog is gone afterwards. */
  function decide(action?: () => void): void {
    dialog = null;
    action?.();
  }

  function closeDialog(): void {
    // Without a decision, a conflict stays. Asking again at once would block the note.
    const closed = dialog;
    dialog = null;
    if (closed?.kind === 'conflict') {
      dialog = { kind: 'confirm', title: 'Not saved', text: 'As long as you do not choose a version, changes to this note are not saved to its file.', keep: 'Choose a version', discard: 'Close the note', onDiscard: () => void notes.discard(closed.note.id) };
    }
  }

  async function solve(target: Note, choice: 'mine' | 'theirs' | 'copy'): Promise<void> {
    dialog = null;
    const solved = await notes.solveConflict(target, choice);
    // A copy of a file from the computer needs a place
    if (!solved && choice === 'copy' && !target.ref && !target.handle) dialog = { kind: 'save', note: target };
  }

  // Pointer, files dropped or pasted

  let rightDown: { x: number; y: number } | null = null;
  const onStage = (e: Event) => (e.target as HTMLElement | null)?.closest('[data-testid="stage"]') != null;

  function onPointerDown(e: PointerEvent): void {
    if (menu && !(e.target as HTMLElement).closest('[data-popover], [data-testid$="-menu-toggle"], [data-testid^="tab-menu"]')) menu = null;
    rightDown = e.button === 2 && e.pointerType === 'mouse' && onStage(e) ? { x: e.clientX, y: e.clientY } : null;
  }

  function onPointerUp(e: PointerEvent): void {
    if (!rightDown || e.button !== 2) return;
    if (Math.hypot(e.clientX - rightDown.x, e.clientY - rightDown.y) <= CLICK_PX) menu = { kind: 'context', x: e.clientX, y: e.clientY };
    rightDown = null;
  }

  const hasFiles = (e: DragEvent) => e.dataTransfer?.types.includes('Files') ?? false;

  function onDragOver(e: DragEvent): void {
    if (e.defaultPrevented) return;
    const text = onStage(e) && e.dataTransfer?.types.some((type) => type === 'text/plain' || type === NOTE_MIME);
    if (!hasFiles(e) && !text) return;
    e.preventDefault();
    dropping = hasFiles(e);
  }

  async function onDrop(e: DragEvent): Promise<void> {
    dropping = false;
    // The sidebar handles its own drops
    if (e.defaultPrevented || !e.dataTransfer) return;
    const stage = activeStage();
    const at = { x: e.clientX - (stage?.left ?? 0), y: e.clientY - (stage?.top ?? 0) };
    if (hasFiles(e)) {
      e.preventDefault();
      for (const file of [...e.dataTransfer.files]) await useFile(file, at);
    } else if (e.dataTransfer.types.includes(NOTE_MIME)) {
      e.preventDefault();
      await openFromNotebook(JSON.parse(e.dataTransfer.getData(NOTE_MIME)) as NoteRef, at);
    } else if (onStage(e)) {
      const text = e.dataTransfer.getData('text/plain');
      e.preventDefault();
      if (text) editor?.insertText(text, at);
    }
  }

  async function onPaste(e: ClipboardEvent): Promise<void> {
    if (e.defaultPrevented || dialog) return;
    const file = [...(e.clipboardData?.files ?? [])].find((f) => f.type.startsWith('image/'));
    if (!file) return;
    e.preventDefault();
    const extension = { 'image/svg+xml': 'svg', 'image/jpeg': 'jpg' }[file.type] ?? 'png';
    await useBytes({ name: `image.${extension}`, bytes: new Uint8Array(await file.arrayBuffer()), handle: null });
  }

  function onHidden(): void {
    if (document.visibilityState === 'hidden') void notes.flushAll();
    else scheduleFileCheck();
  }

  function onBeforeUnload(e: BeforeUnloadEvent): void {
    rememberTabs();
    if (!notes.anyUnsaved) return;
    void notes.flushAll();
    e.preventDefault();
  }

  onMount(() => {
    initUi();
    ui.narrow.v = innerWidth <= 1250;
    ui.onDocumentChange = changeDocument;
    document.addEventListener('visibilitychange', onHidden);
    const interval = setInterval(() => {
      if (document.visibilityState === 'visible') void notes.checkFiles();
    }, CHECK_FILES_MS);
    void start();
    return () => {
      document.removeEventListener('visibilitychange', onHidden);
      clearInterval(interval);
      clearTimeout(checkTimer);
      ui.onDocumentChange = null;
      store?.close();
      stopUi();
    };
  });
</script>

<svelte:window
  onkeydown={onKeyDown}
  onkeyup={(e) => editor?.keyUp(e)}
  onpointerdowncapture={onPointerDown}
  onpointerupcapture={onPointerUp}
  ondragover={onDragOver}
  ondragleave={(e) => { if (!e.relatedTarget) dropping = false; }}
  ondrop={(e) => void onDrop(e)}
  onpaste={(e) => void onPaste(e)}
  onresize={() => (ui.narrow.v = innerWidth <= 1250)}
  onfocus={scheduleFileCheck}
  onbeforeunload={onBeforeUnload}
/>

<div class={['app', { 'left-handed': ui.prefs.v.leftHanded }]} data-testid="app">
  <!-- Everything below the overview: covered by it, never resized or hidden -->
  <div class="app-below" class:left-handed={ui.prefs.v.leftHanded} bind:this={belowOverview} inert={overviewOpen}>
  {#if ui.prefs.v.sidebar && showBars}
    <Sidebar
      appMenuOpen={menu?.kind === 'app'}
      onAppMenu={(anchor) => openMenu('app', anchor)}
      {store}
      page={ui.prefs.v.sidebarPage}
      {config}
      {fonts}
      onChangeConfig={setConfig}
      onOpenNote={(ref) => void openFromNotebook(ref)}
      onFollowMove={(from, to) => void notes.followMove(from, to)}
      onForgetEntry={(where) => notes.forget(where)}
      onNewNote={() => void notes.add()}
      onCreateNote={(workspace, segments) => notes.createIn(workspace, segments)}
      openNote={note?.ref ?? null}
      onClose={() => setPref('sidebar', false)}
    />
  {/if}

  <div class="window">
  <Header
    title={note?.title ?? 'Rnote'}
    subtitle={folder}
    dirty={note?.dirty ?? false}
    canSave={editor !== null}
    saveState={note?.saveState ?? 'saved'}
    zoom={note?.state?.zoom ?? 1}
    hasEditor={editor !== null}
    {fixedSize}
    canvasMenuOpen={menu?.kind === 'canvas'}
    appMenuOpen={menu?.kind === 'app'}
    onNewTab={() => void notes.add()}
    onOverview={() => (overviewOpen = !overviewOpen)}
    onSave={() => void save()}
    onCanvasMenu={(anchor) => openMenu('canvas', anchor)}
    onAppMenu={(anchor) => openMenu('app', anchor)}
    onZoomOut={() => zoomBy(1 / 1.1)}
    onZoomReset={() => editor?.zoomTo(1)}
    onZoomIn={() => zoomBy(1.1)}
    onZoomFit={() => editor?.zoomToPageWidth()}
    onAddPage={() => editor?.addPage()}
    onRemovePage={() => editor?.removePage()}
    onResizeFit={() => editor?.resizeToFitContent()}
  />

  {#if showBars}
    <TabBar
      tabs={notes.list}
      activeId={notes.activeId}
      onSelect={(id) => notes.activate(id)}
      onClose={(id) => void closeNote(id)}
      onMenu={(id, anchor) => openMenu('tab', anchor, id)}
      onNewTab={() => void notes.add()}
      onDragMove={(id, to) => {
        const from = notes.list.findIndex((n) => n.id === id);
        if (from >= 0) notes.move(id, to - from);
      }}
    />
  {:else}
    <button class="btn focus-exit" type="button" data-testid="focus-exit" onclick={toggleFocusMode}>Show bars</button>
  {/if}

  <div class="workspace">
    <main class="stage-wrap" data-testid="stage-wrap">
      {#each notes.list as open (open.id)}
        <EditorView note={open} {notes} config={() => pens} {onReady} />
      {/each}

      {#if showBars}
        <ColorBar onColorChanged={setColor} />
        <Toolbar
          {tool}
          canUndo={note?.state?.canUndo ?? false}
          canRedo={note?.state?.canRedo ?? false}
          onTool={setTool}
          onUndo={() => editor?.undo()}
          onRedo={() => editor?.redo()}
          onToolBlocked={() => (ui.panel.v = 'tool')}
        />
        {#if ui.panel.v === 'tool' && config}
          <SettingsBar {config} {tool} {fonts} onChange={setConfig} onTextFormat={formatText} onInsertText={(text) => editor?.insertText(text)} onSelection={selectionAction} />
        {/if}
      {/if}

      {#if unsaved}
        {@const found = unsaved}
        <section class="notice" aria-labelledby="recovery-title" data-testid="recovery-offer">
          <p id="recovery-title" role="status">
            {found.title} has unsaved changes from {new Date(found.time).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' })}.
          </p>
          <button class="btn" type="button" data-testid="recovery-delete" onclick={() => deleteUnsaved(found)}>Delete</button>
          <button class="btn" type="button" data-testid="recovery-later" onclick={() => { putOff.add(found.id); void offerUnsaved(); }}>Later</button>
          <button class="btn btn-primary" type="button" data-testid="recovery-restore" onclick={() => void restoreUnsaved(found)}>Open</button>
        </section>
      {/if}

      {#if dropping}
        <div class="drop" aria-hidden="true"><span>Drop files here to open or add them</span></div>
      {/if}

    </main>
  </div>
  </div>
  </div>

  {#if overviewMounted || overviewOpen}
    <Overview
      tabs={notes.list}
      activeId={notes.activeId}
      stage={overviewStage}
      onSelect={(id) => notes.activate(id)}
      onClose={(id) => void closeNote(id)}
      onNewTab={() => void notes.add()}
      onCloseOverview={() => { overviewOpen = false; overviewMounted = false; }}
    />
  {/if}

  {#if busy}
    <div class="busy" role="status" data-testid="busy">
      <div class="busy-card"><div class="spinner" aria-hidden="true"></div><span>{busy}</span></div>
    </div>
  {/if}

  <Overlays />

  {#if menu}
    <Menu
      title={{ app: 'Main menu', canvas: 'Canvas menu', tab: 'Tab menu', context: 'Note menu' }[menu.kind]}
      entries={menuEntries()}
      x={menu.x}
      y={menu.y}
      width={menu.kind === 'canvas' ? 300 : menu.kind === 'app' ? 264 : 210}
      anchor={menu.anchor}
      testId={`${menu.kind}-menu`}
      onClose={() => (menu = null)}
    />
  {/if}

  {#if dialog?.kind === 'confirm'}
    {@const open = dialog}
    <Dialog id="confirm-dialog" alert title={open.title} onEscape={() => (dialog = null)}>
      <p data-testid="confirm-text">{open.text}</p>
      {#snippet actions()}
        <button class="btn" type="button" data-testid="confirm-cancel" data-autofocus onclick={() => (dialog = null)}>{open.keep}</button>
        <button class="btn btn-danger" type="button" data-testid="confirm-discard" onclick={() => decide(open.onDiscard)}>{open.discard}</button>
        {#if open.onSave}
          <button class="btn btn-primary" type="button" data-testid="confirm-save" onclick={() => decide(open.onSave)}>Save</button>
        {/if}
      {/snippet}
    </Dialog>
  {:else if dialog?.kind === 'conflict'}
    {@const target = dialog.note}
    <Dialog id="conflict-dialog" alert title={`${target.title} was changed elsewhere`} onEscape={closeDialog}>
      <p>Another window or program changed the file of this note. Which version do you want to keep?</p>
      {#snippet actions()}
        <button class="btn" type="button" data-testid="conflict-theirs" onclick={() => void solve(target, 'theirs')}>The other version</button>
        <button class="btn" type="button" data-testid="conflict-mine" onclick={() => void solve(target, 'mine')}>This version</button>
        <button class="btn btn-primary" type="button" data-testid="conflict-copy" data-autofocus onclick={() => void solve(target, 'copy')}>Keep both</button>
      {/snippet}
    </Dialog>
  {:else if dialog?.kind === 'save'}
    {@const { note: target, then } = dialog}
    <SaveDialog
      {store}
      name={target.fileName === null ? 'New note' : target.title}
      onNotebook={async (workspace, segments, name) => {
        const saved = await notes.saveToNotebook(target, workspace, segments, name);
        if (saved) then?.();
        return saved;
      }}
      onComputer={async (name) => {
        const saved = await notes.saveToComputer(target, name);
        if (saved) then?.();
        return saved;
      }}
      onClose={() => (dialog = null)}
    />
  {:else if dialog?.kind === 'import-pdf'}
    <ImportPdfDialog name={dialog.file.name} bytes={dialog.file.bytes} transfer={dialog.note.editor?.transfer ?? null} onClose={() => (dialog = null)} />
  {:else if dialog?.kind === 'import-xopp'}
    <ImportXoppDialog name={dialog.file.name} bytes={dialog.file.bytes} transfer={dialog.note.editor?.transfer ?? null} onClose={() => (dialog = null)} onDone={() => (dialog = null)} />
  {:else if dialog?.kind === 'export'}
    <ExportDialog which={dialog.which} title={note?.title ?? 'Rnote'} hasSelection={(note?.state?.selected ?? 0) > 0} transfer={editor?.transfer ?? null} onClose={() => (dialog = null)} />
  {:else if dialog?.kind === 'about'}
    <AboutDialog onClose={() => (dialog = null)} />
  {:else if dialog?.kind === 'shortcuts'}
    <ShortcutsDialog onClose={() => (dialog = null)} />
  {/if}

  <input class="visually-hidden" bind:this={fileInput} type="file" tabindex="-1" aria-hidden="true" data-testid="file-input" />
</div>

<style>
  .app {
    display: flex;
    position: relative;
    height: 100dvh;
    width: 100vw;
    overflow: hidden;
    background: var(--app-bg);
  }
  .app.left-handed { flex-direction: row-reverse; }
  /* The window below the overview: a flex row exactly like .app was, so nothing moves when it opens */
  .app-below {
    display: flex;
    flex: 1 1 auto;
    min-width: 0;
    height: 100%;
    width: 100%;
    position: relative;
  }
  .app-below.left-handed { flex-direction: row-reverse; }
  .window {
    flex: 1 1 auto;
    min-width: 0;
    display: flex;
    flex-direction: column;
  }
  .workspace {
    flex: 1 1 auto;
    min-height: 0;
    display: flex;
    position: relative;
  }
  .stage-wrap {
    flex: 1 1 auto;
    min-width: 0;
    position: relative;
    overflow: hidden;
  }
  /* Small and without a backdrop, so that drawing stays possible */
  .notice {
    position: absolute;
    z-index: 20;
    top: 76px;
    left: 50%;
    transform: translateX(-50%);
    width: max-content;
    max-width: min(92%, 620px);
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    justify-content: flex-end;
    gap: 8px;
    padding: 10px 14px;
    border: 1px solid var(--border);
    border-radius: 14px;
    background: var(--surface);
    color: var(--text);
    box-shadow: var(--shadow-3);
  }
  .notice p {
    flex: 1 1 220px;
    margin: 0;
    font-size: 0.88rem;
  }
  .focus-exit {
    position: fixed;
    z-index: 20;
    right: 12px;
    bottom: 12px;
    opacity: 0.6;
  }
  .visually-hidden {
    position: absolute;
    width: 1px;
    height: 1px;
    overflow: hidden;
    clip-path: inset(50%);
  }
</style>
