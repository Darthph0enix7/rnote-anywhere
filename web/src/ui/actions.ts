  // The actions of the app menu, the canvas menu and the shortcut keys. They
  // are filled in by App.svelte each time a menu opens or a key is pressed.
  import type { EngineConfig } from '../editor/config';
  import type { Editor, EditorState, PenStyle } from '../editor/editor';
  import type { Color } from '../editor/background';
  import type { MenuEntry } from './Menu.svelte';

  export type ExtraDialog =
    | { id: 'shortcuts' } | { id: 'about' } | { id: 'clear' } | { id: 'discard' }
    | { id: 'import-pdf'; name: string; bytes: Uint8Array } | { id: 'import-xopp'; name: string; bytes: Uint8Array }
    | { id: 'export-doc' } | { id: 'export-pages' } | { id: 'export-selection' } | { id: 'export-preview'; url: string; name: string };

  export interface Actions {
    editor(): Editor | null;
    state(): EditorState | null;
    applyTool(tool: PenStyle): void;
    selectedTool(): PenStyle;
    // Tabs
    newTab(): void;
    closeTab(): void;
    closeTabById(id: number): void;
    selectTab(id: number): void;
    moveTab(id: number, delta: number): void;
    toggleOverview(): void;
    // Files
    newDocument(): void;
    openFile(): void;
    save(): void;
    saveAs(): void;
    clearDocument(): void;
    importFile(): void;
    exportDocument(): void;
    exportPages(): void;
    exportSelection(): void;
    printDocument(): void;
    // Clipboard
    copy(): void;
    cut(): void;
    paste(at?: { x: number; y: number }): void;
    // View
    zoomIn(): void;
    zoomOut(): void;
    zoomReset(): void;
    zoomFit(): void;
    toggleFullscreen(): void;
    addPage(): void;
    removePage(): void;
    resizeToFit(): void;
    returnToOrigin(): void;
    toggleSnap(): void;
    toggleSounds(): void;
    toggleTouchDrawing(): void;
    toggleRespectBorders(): void;
    toggleBlockPinch(): void;
    // Panels
    openSettings(): void;
    toggleSidebar(): void;
    toggleFocusMode(): void;
    toggleLeftHanded(): void;
    setTheme(theme: 'system' | 'light' | 'dark'): void;
    toggleTheme(): void;
    // Other windows, dialogs, debugging
    newWindow(): void;
    openDialog(dialog: ExtraDialog): void;
    reopenTabFromStorage(): void;
    copyPenLog(): void;
    exportEngineState(): void;
    exportEngineConfig(): void;
    // Engine configuration
    config(): EngineConfig | null;
    configFromEngine(): EngineConfig | null;
    changeConfig(change: (draft: EngineConfig) => void): void;
    setActiveColor(which: 'stroke' | 'fill', color: Color): void;
    // Menus
    canvasMenu(anchor: HTMLElement): void;
    appMenu(anchor: HTMLElement): void;
    // Context menu of the canvas
    contextMenu(x: number, y: number): void;
    // Toast
    toast(message: string, kind?: 'info' | 'error'): void;
    // Document type
    fixedSize(): boolean;
  }

  export function openMenuAbove(anchor: HTMLElement, width = 280): { x: number; y: number } {
    const rect = anchor.getBoundingClientRect();
    return { x: Math.max(8, rect.right - width), y: rect.bottom + 6 };
  }

  export type MenuBuilder = (a: Actions) => MenuEntry[];
