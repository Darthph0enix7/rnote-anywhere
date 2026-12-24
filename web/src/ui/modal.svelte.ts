// A tiny modal layer. Dialogs and menus are rendered into the overlay layer
// outside the application tree, so opening, closing or changing one never
// moves the drawing area and never touches the drawing canvas.

export type ModalKind = 'dialog' | 'sheet' | 'menu' | 'tooltip';

export interface ModalEntry {
  readonly id: string;
  readonly kind: ModalKind;
  readonly label: string;
  /** The element that took the focus before this layer opened. */
  readonly previous: HTMLElement | null;
  /** Put the focus back on `previous` when this layer closes. */
  restore: boolean;
  onEscape?: () => void;
  /** Called when a pointer goes down outside of this layer and its children. */
  onOutside?: (e: PointerEvent) => void;
}

export class ModalStack {
  private entries: ModalEntry[] = [];
  private seq = 0;
  private readonly onChange: () => void;

  constructor(onChange: () => void) {
    this.onChange = onChange;
  }

  get list(): readonly ModalEntry[] {
    return this.entries;
  }

  has(kind?: ModalKind): boolean {
    return kind ? this.entries.some((e) => e.kind === kind) : this.entries.length > 0;
  }

  /** The topmost dialog or sheet, which decides where Escape goes. */
  topBlocking(): ModalEntry | undefined {
    for (let i = this.entries.length - 1; i >= 0; i -= 1) {
      const kind = this.entries[i]!.kind;
      if (kind === 'dialog' || kind === 'sheet') return this.entries[i];
    }
    return undefined;
  }

  open(entry: Omit<ModalEntry, 'id' | 'previous'> & { previous?: HTMLElement | null }): string {
    this.seq += 1;
    const id = `m${this.seq}`;
    const previous = entry.previous ??
      (typeof document !== 'undefined' ? (document.activeElement as HTMLElement | null) : null);
    this.entries.push({ ...entry, id, previous });
    this.onChange();
    return id;
  }

  close(id: string): void {
    const index = this.entries.findIndex((e) => e.id === id);
    if (index < 0) return;
    const [entry] = this.entries.splice(index, 1);
    this.onChange();
    if (entry?.restore && entry.previous && entry.previous.isConnected && typeof entry.previous.focus === 'function') {
      entry.previous.focus({ preventScroll: true });
    }
  }

  closeKind(kind: ModalKind): void {
    const doomed = this.entries.filter((e) => e.kind === kind);
    for (const entry of doomed) this.close(entry.id);
  }

  /** Escape: dismiss the popups and menus first, then the topmost dialog or sheet. */
  escape(): boolean {
    const top = this.deepestOf(['menu', 'tooltip']);
    if (top) {
      const handled = top.onEscape;
      if (handled) handled();
      else this.close(top.id);
      return true;
    }
    const blocking = this.topBlocking();
    if (blocking) {
      const handled = blocking.onEscape;
      if (handled) handled();
      else this.close(blocking.id);
      return true;
    }
    return false;
  }

  private deepestOf(kinds: ModalKind[]): ModalEntry | undefined {
    for (let i = this.entries.length - 1; i >= 0; i -= 1) {
      if (kinds.includes(this.entries[i]!.kind)) return this.entries[i];
    }
    return undefined;
  }
}
