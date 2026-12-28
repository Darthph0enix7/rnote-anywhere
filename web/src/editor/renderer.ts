// Draws the document as 512x512 device pixel tiles and the live stroke on a canvas above them.
//
// Every tile has two layers: the page with everything below ink, and the ink. While a highlighter
// stroke is drawn, the ink is shown on a canvas above the live stroke, where it will end up.
//
// Tiles are drawn on the main thread in short slices. The public interface does not depend on
// that, so drawing can move to workers or WebGL once a real tablet has been measured.

import { StrokeKind, type WebEngine } from '../engine-pkg/ink_web';
import { drawBackground, drawBorders, drawOrigin, type DocumentConfig } from './background';
import { decode, emptyBox, replay, type Box, type Ctx, type DrawList } from './replay';
import { StrokeResources } from './resources';

export const TILE = 512;
const MAX_TILES = 128;
/** Time per frame for drawing tiles, so that input is handled in between. */
const SLICE_MS = 8;
const DEFAULT_DESK_COLOR = '#d5d7db';

interface Tile {
  canvas: HTMLCanvasElement;
  ctx: CanvasRenderingContext2D;
  /** Strokes of the ink layer. Null if the tile has none. */
  ink: CanvasRenderingContext2D | null;
  col: number;
  row: number;
  scale: number;
  dirty: boolean;
  lastUsed: number;
}

/** Tile indices touched by a document area at the given scale. */
export function tileRange(area: Box, scale: number) {
  return {
    col0: Math.floor((area.x0 * scale) / TILE),
    row0: Math.floor((area.y0 * scale) / TILE),
    col1: Math.ceil((area.x1 * scale) / TILE) - 1,
    row1: Math.ceil((area.y1 * scale) / TILE) - 1,
  };
}

export function intersects(a: Box, b: Box): boolean {
  return a.x0 < b.x1 && b.x0 < a.x1 && a.y0 < b.y1 && b.y0 < a.y1;
}

const contains = (a: Box, b: Box) =>
  a.x0 <= b.x0 && a.y0 <= b.y0 && a.x1 >= b.x1 && a.y1 >= b.y1;

function toBox(v: ArrayLike<number>, i = 0): Box {
  return { x0: v[i]!, y0: v[i + 1]!, x1: v[i + 2]!, y1: v[i + 3]! };
}

function context(canvas: HTMLCanvasElement, options?: CanvasRenderingContext2DSettings) {
  const ctx = canvas.getContext('2d', options);
  if (!ctx) throw new Error('This browser can not provide a 2D canvas.');
  return ctx;
}

export class Renderer {
  readonly page = document.createElement('canvas');
  readonly live = document.createElement('canvas');
  /** Ink above the live stroke. Only visible while that stroke belongs below ink. */
  readonly over = document.createElement('canvas');
  private readonly overCtx = context(this.over);
  /** What the pen shows: shapes in progress, selection handles, the laser. */
  readonly overlay = document.createElement('canvas');
  private readonly overlayCtx = context(this.overlay);
  private overlayUsed = false;
  private disposed = false;
  private overlayFrame = 0;
  private split = false;
  private readonly pageCtx = context(this.page, { alpha: false });
  private readonly liveCtx = context(this.live, { desynchronized: true });
  /** Final ink of the live stroke. The changing tail is drawn on top of a copy of it. */
  private readonly ink = document.createElement('canvas');
  private readonly inkCtx = context(this.ink);
  private tail: Box | null = null;
  private liveUsed = false;
  /** The live stroke is finished and may be cleared once the tiles contain it. */
  private liveDone = false;

  private readonly tiles = new Map<string, Tile>();
  private readonly lists = new Map<bigint, DrawList>();
  private readonly resources: StrokeResources;
  private config: DocumentConfig;
  private bounds: Box;
  private dpr = 1;
  private tileScale = 1;
  private frame = 0;
  private clock = 0;

  /** Around the page. Comes from the theme of the app. */
  private deskColor = DEFAULT_DESK_COLOR;

  /** To be called when the theme changed. */
  updateTheme(): void {
    const color = getComputedStyle(document.documentElement).getPropertyValue('--desk').trim();
    this.deskColor = color || DEFAULT_DESK_COLOR;
    this.requestFrame();
  }

  constructor(private readonly engine: WebEngine) {
    this.config = JSON.parse(engine.document_config()) as DocumentConfig;
    this.bounds = toBox(engine.document_bounds());
    this.resources = new StrokeResources(engine, () => {
      for (const tile of this.tiles.values()) tile.dirty = true;
      this.requestFrame();
    });
  }

  /** The size of the view in device pixels. */
  private viewWidth = 1;
  private viewHeight = 1;
  /** What the last frame showed. */
  private shown = '';

  /**
   * The canvases always have the size of the window, also when the view is smaller. A new size
   * clears them and costs time, and the view changes in every frame while the sidebar moves.
   */
  resize(width: number, height: number, dpr: number): void {
    this.dpr = dpr;
    this.viewWidth = Math.max(1, Math.round(width * dpr));
    this.viewHeight = Math.max(1, Math.round(height * dpr));
    const w = Math.max(this.viewWidth, Math.round(window.innerWidth * dpr));
    const h = Math.max(this.viewHeight, Math.round(window.innerHeight * dpr));
    for (const canvas of [this.page, this.live, this.over, this.overlay, this.ink]) {
      if (canvas.width !== w) canvas.width = w;
      if (canvas.height !== h) canvas.height = h;
      canvas.style.width = `${w / dpr}px`;
      canvas.style.height = `${h / dpr}px`;
    }
    this.tileScale = this.scale();
  }

  private frameKey(): string {
    const b = this.bounds;
    return [...this.origin(), this.scale(), this.page.width, this.page.height, b.x0, b.y0, b.x1, b.y1].join();
  }

  /** Draw in this frame instead of the next one, if there is anything new to show. */
  drawResized(): void {
    const waiting = this.frame !== 0;
    this.update();
    const dirty = [...this.tiles.values()].some((tile) => tile.dirty && tile.lastUsed === this.clock);
    cancelAnimationFrame(this.frame);
    this.frame = 0;
    if (waiting || dirty || this.frameKey() !== this.shown) this.drawFrame(performance.now());
  }

  /** Draw tiles at the current zoom. While zooming, the old ones are shown scaled instead. */
  settleZoom(): void {
    this.tileScale = this.scale();
    this.requestFrame();
  }

  private scale(): number {
    return this.engine.view()[2]! * this.dpr;
  }

  /** Document to device pixels. The offset is whole pixels, so tiles and live ink line up. */
  private origin(): [number, number] {
    const view = this.engine.view();
    return [Math.round(view[0]! * this.dpr), Math.round(view[1]! * this.dpr)];
  }

  /**
   * Take over all changes the engine reports. If a stroke was only added on top of its layer, it is
   * drawn onto the existing tiles instead of drawing them again.
   */
  update(added = false): void {
    const changes = this.engine.take_changes();
    if (changes.all) {
      this.tiles.clear();
      this.lists.clear();
      this.resources.clear();
    }
    for (const key of changes.strokes) {
      this.lists.delete(key);
      this.resources.forget(key);
    }
    const damage = changes.damage;
    const areas: Box[] = [];
    for (let i = 0; i < damage.length; i += 4) areas.push(toBox(damage, i));
    const top = added && !changes.all && changes.strokes.length === 1 ? changes.strokes[0]! : null;
    changes.free();
    const append = top !== null && areas.every((area) => this.isTopOfLayer(top, area));
    if (!append) for (const area of areas) this.damage(area);

    const bounds = toBox(this.engine.document_bounds());
    const old = this.bounds;
    this.bounds = bounds;
    for (const tile of this.tiles.values()) {
      const area = this.tileArea(tile);
      // Fully inside both means that nothing changed for this tile
      if (!(contains(old, area) && contains(bounds, area))) {
        if (old.x0 !== bounds.x0 || old.y0 !== bounds.y0 || old.x1 !== bounds.x1 || old.y1 !== bounds.y1) {
          tile.dirty = true;
        }
      }
    }
    if (append) this.appendStroke(top, areas);
    this.requestFrame();
  }

  private isTopOfLayer(key: bigint, area: Box): boolean {
    const below = this.engine.is_below_ink(key);
    const keys = this.engine.strokes_in(area.x0, area.y0, area.x1, area.y1);
    return keys.filter((k) => this.engine.is_below_ink(k) === below).at(-1) === key;
  }

  private appendStroke(key: bigint, areas: Box[]): void {
    const below = this.engine.is_below_ink(key);
    for (const tile of this.tiles.values()) {
      const area = this.tileArea(tile);
      if (tile.dirty || !areas.some((a) => intersects(area, a))) continue;
      if (tile.scale !== this.tileScale || tile.lastUsed !== this.clock) {
        // Not on the screen, so it can wait
        tile.dirty = true;
        continue;
      }
      const ctx = below ? tile.ctx : (tile.ink ??= this.newLayer());
      this.begin(ctx, tile);
      this.drawStroke(ctx, key, area);
      ctx.restore();
    }
  }

  /** The page settings changed. */
  updateConfig(): void {
    this.config = JSON.parse(this.engine.document_config()) as DocumentConfig;
    for (const tile of this.tiles.values()) tile.dirty = true;
    this.update();
  }

  private damage(area: Box): void {
    for (const tile of this.tiles.values()) {
      if (intersects(this.tileArea(tile), area)) tile.dirty = true;
    }
  }

  // Live stroke

  /** Draw new ink and replace the tail. Call after passing pen samples to the engine. */
  drawLive(): void {
    if (this.liveDone) this.clearLive();
    this.liveUsed = true;
    const split = this.engine.live_is_below_ink();
    if (split !== this.split) {
      this.split = split;
      this.requestFrame();
    }
    this.live.style.opacity = String(this.engine.live_opacity());
    const added = decode(this.engine.take_new_ink());
    const tail = decode(this.engine.live_tail());
    const [ox, oy] = this.origin();
    const scale = this.scale();
    const place = (ctx: Ctx) => ctx.setTransform(scale, 0, 0, scale, -ox, -oy);

    place(this.inkCtx);
    replay(this.inkCtx, added);

    // Only repaint what changed: the old tail, the new ink and the new tail
    const area = emptyBox();
    for (const box of [this.tail, added.box, tail.box]) {
      if (!box) continue;
      area.x0 = Math.min(area.x0, box.x0);
      area.y0 = Math.min(area.y0, box.y0);
      area.x1 = Math.max(area.x1, box.x1);
      area.y1 = Math.max(area.y1, box.y1);
    }
    this.tail = tail.box;
    const x = Math.max(0, Math.floor(area.x0 * scale - ox) - 2);
    const y = Math.max(0, Math.floor(area.y0 * scale - oy) - 2);
    const w = Math.min(this.live.width, Math.ceil(area.x1 * scale - ox) + 2) - x;
    const h = Math.min(this.live.height, Math.ceil(area.y1 * scale - oy) + 2) - y;
    const ctx = this.liveCtx;
    if (w > 0 && h > 0) {
      ctx.setTransform(1, 0, 0, 1, 0, 0);
      ctx.clearRect(x, y, w, h);
      ctx.drawImage(this.ink, x, y, w, h, x, y, w, h);
    }
    place(ctx);
    replay(ctx, tail);
  }

  /** The stroke is part of the document now. Keeps showing it until the tiles are up to date. */
  finishLive(added: boolean): void {
    this.liveDone = true;
    this.update(added);
  }

  clearLive(): void {
    this.liveDone = false;
    this.tail = null;
    if (this.split) {
      this.split = false;
      this.requestFrame();
    }
    if (!this.liveUsed) return;
    this.liveUsed = false;
    for (const ctx of [this.liveCtx, this.inkCtx]) {
      ctx.setTransform(1, 0, 0, 1, 0, 0);
      ctx.clearRect(0, 0, this.live.width, this.live.height);
    }
  }

  // Overlay

  /** Redraw only the overlay, for example because the pen hovers over a handle. */
  requestOverlay(): void {
    if (this.frame || this.overlayFrame) return;
    this.overlayFrame = requestAnimationFrame((now) => {
      this.overlayFrame = 0;
      this.drawOverlay(now);
    });
  }

  private drawOverlay(now: number): void {
    if (this.disposed) return;
    const animated = this.engine.needs_animation_frame() && this.engine.animation_frame(now);
    const data = this.engine.pen_overlay();
    const ctx = this.overlayCtx;
    if (this.overlayUsed) {
      ctx.setTransform(1, 0, 0, 1, 0, 0);
      ctx.clearRect(0, 0, this.overlay.width, this.overlay.height);
    }
    this.overlayUsed = data.length > 0 || this.debug;
    if (this.overlayUsed) {
      const [ox, oy] = this.origin();
      const scale = this.scale();
      ctx.setTransform(scale, 0, 0, scale, -ox, -oy);
      replay(ctx, decode(data));
      if (this.debug) this.drawDebug(ctx);
    }
    if (animated) this.requestOverlay();
  }

  /** Shows bounds, hitboxes, positions and statistics. */
  debug = false;

  private drawDebug(ctx: CanvasRenderingContext2D): void {
    replay(ctx, decode(this.engine.debug_overlay()));
    const [total, inView, selected, trashed] = this.engine.debug_statistics();
    const lines = [
      `strokes in store: ${total}`,
      `strokes in current viewport: ${inView}`,
      `strokes selected: ${selected}`,
      `strokes trashed: ${trashed}`,
      `tiles: ${this.tiles.size}`,
    ];
    const [width, height, margin] = [270, 100, 20];
    ctx.setTransform(this.dpr, 0, 0, this.dpr, 0, 0);
    const right = this.viewWidth / this.dpr - margin;
    ctx.fillStyle = 'rgba(26, 26, 26, 0.8)';
    ctx.fillRect(right - width, margin, width, height);
    ctx.fillStyle = 'rgb(204, 255, 255)';
    ctx.font = '12px monospace';
    ctx.textAlign = 'right';
    ctx.textBaseline = 'top';
    lines.forEach((line, i) => ctx.fillText(line, right - 10, margin + 10 + i * 17));
  }

  /** A picture of what is shown at the moment, not larger than the given size in pixels. */
  thumbnail(maxWidth: number, maxHeight: number): HTMLCanvasElement {
    let [width, height] = [this.viewWidth, this.viewHeight];
    const factor = Math.min(1, maxWidth / width, maxHeight / height);
    const w = Math.max(1, Math.round(width * factor));
    const h = Math.max(1, Math.round(height * factor));
    let from = this.page;
    // In halves, because thin lines get lost in one large step
    for (;;) {
      const last = width <= 2 * w || height <= 2 * h;
      const canvas = document.createElement('canvas');
      canvas.width = last ? w : Math.ceil(width / 2);
      canvas.height = last ? h : Math.ceil(height / 2);
      const ctx = context(canvas);
      ctx.imageSmoothingQuality = 'high';
      ctx.drawImage(from, 0, 0, width, height, 0, 0, canvas.width, canvas.height);
      if (last) return canvas;
      from = canvas;
      [width, height] = [canvas.width, canvas.height];
    }
  }

  // Frames

  requestFrame(): void {
    if (!this.frame) this.frame = requestAnimationFrame((now) => this.drawFrame(now));
  }

  /** Whether all visible tiles are drawn. For tests. */
  get idle(): boolean {
    return this.frame === 0 && this.overlayFrame === 0;
  }

  private tileArea(tile: Tile): Box {
    const size = TILE / tile.scale;
    return {
      x0: tile.col * size,
      y0: tile.row * size,
      x1: (tile.col + 1) * size,
      y1: (tile.row + 1) * size,
    };
  }

  /** Stop drawing for good. Pictures that finish loading later have no effect. */
  dispose(): void {
    this.disposed = true;
    cancelAnimationFrame(this.frame);
    cancelAnimationFrame(this.overlayFrame);
  }

  private drawFrame(now: number): void {
    if (this.disposed) return;
    this.frame = 0;
    cancelAnimationFrame(this.overlayFrame);
    this.overlayFrame = 0;
    this.clock++;
    this.shown = this.frameKey();
    const start = performance.now();
    const [ox, oy] = this.origin();
    const scale = this.scale();
    const { width, height } = this.page;
    const visible: Box = {
      x0: Math.max(ox / scale, this.bounds.x0),
      y0: Math.max(oy / scale, this.bounds.y0),
      x1: Math.min((ox + width) / scale, this.bounds.x1),
      y1: Math.min((oy + height) / scale, this.bounds.y1),
    };

    let pending = false;
    const current: Tile[] = [];
    if (visible.x0 < visible.x1 && visible.y0 < visible.y1) {
      const range = tileRange(visible, this.tileScale);
      for (let row = range.row0; row <= range.row1; row++) {
        for (let col = range.col0; col <= range.col1; col++) {
          const key = `${this.tileScale}/${col}/${row}`;
          let tile = this.tiles.get(key);
          if (!tile || tile.dirty) {
            // Always draw at least one, so that slow devices make progress too
            if (performance.now() - start < SLICE_MS || !pending) {
              const late = performance.now() - start >= SLICE_MS;
              tile = this.drawTile(tile ?? this.newTile(key, col, row));
              pending ||= late;
            } else {
              pending = true;
            }
          }
          if (tile) {
            tile.lastUsed = this.clock;
            current.push(tile);
          }
        }
      }
    }

    if (!pending && this.liveDone) this.clearLive();
    this.compose(current, visible, ox, oy, scale, pending || this.tileScale !== scale);
    // Everything requested so far is done
    cancelAnimationFrame(this.frame);
    this.frame = 0;
    if (pending) this.requestFrame();
    this.evict();
    this.drawOverlay(now);
  }

  private compose(
    current: Tile[],
    visible: Box,
    ox: number,
    oy: number,
    scale: number,
    incomplete: boolean,
  ): void {
    const ctx = this.pageCtx;
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    this.over.style.visibility = this.split ? 'visible' : 'hidden';
    if (this.split) this.overCtx.clearRect(0, 0, this.over.width, this.over.height);
    ctx.fillStyle = this.deskColor;
    ctx.fillRect(0, 0, this.page.width, this.page.height);
    if (visible.x0 >= visible.x1 || visible.y0 >= visible.y1) return;

    const b = this.bounds;
    const blur = 12 * this.dpr;
    // Only the visible part, because blurring the shadow of a huge page is slow
    const left = Math.max(b.x0 * scale - ox, -2 * blur);
    const top = Math.max(b.y0 * scale - oy, -2 * blur);
    const right = Math.min(b.x1 * scale - ox, this.page.width + 2 * blur);
    const bottom = Math.min(b.y1 * scale - oy, this.page.height + 2 * blur);
    const edgeVisible = left > 0 || top > 0 || right < this.page.width || bottom < this.page.height;
    ctx.save();
    if (edgeVisible) {
      ctx.shadowColor = 'rgba(0, 0, 0, 0.25)';
      ctx.shadowBlur = blur;
    }
    const c = this.config.background.color;
    ctx.fillStyle = `rgb(${c.r * 255}, ${c.g * 255}, ${c.b * 255})`;
    ctx.fillRect(left, top, right - left, bottom - top);
    ctx.restore();
    // The part outside of the document. The tiles contain the rest, below the strokes.
    ctx.setTransform(scale, 0, 0, scale, -ox, -oy);
    drawOrigin(ctx, this.config, scale / this.dpr);
    ctx.setTransform(1, 0, 0, 1, 0, 0);

    const inkCtx = this.split ? this.overCtx : ctx;
    const shown: { tile: Tile; x: number; y: number; size: number }[] = [];
    const place = (tile: Tile) => {
      const f = scale / tile.scale;
      const [x, y] = [tile.col * TILE * f - ox, tile.row * TILE * f - oy];
      ctx.drawImage(tile.canvas, x, y, TILE * f, TILE * f);
      shown.push({ tile, x, y, size: TILE * f });
    };
    if (incomplete) {
      // Tiles of other zoom levels are better than nothing until the sharp ones are there
      for (const tile of this.substitutes(visible, current)) {
        tile.lastUsed = this.clock;
        place(tile);
      }
    }
    current.forEach(place);
    // The page borders and the origin keep their size on screen, so they are drawn over the tiles
    ctx.save();
    ctx.setTransform(scale, 0, 0, scale, -ox, -oy);
    ctx.beginPath();
    ctx.rect(visible.x0, visible.y0, visible.x1 - visible.x0, visible.y1 - visible.y0);
    ctx.clip();
    drawBorders(ctx, this.config, visible, scale / this.dpr);
    drawOrigin(ctx, this.config, scale / this.dpr);
    ctx.restore();
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    for (const { tile, x, y, size } of shown) {
      // The page of this tile covers other zoom levels, their ink must not remain above it
      if (this.split && incomplete) inkCtx.clearRect(x, y, size, size);
      if (tile.ink) inkCtx.drawImage(tile.ink.canvas, x, y, size, size);
    }
  }

  /**
   * Tiles of other zoom levels to show below the current ones, the best last. Levels that would be
   * covered completely are left out, because every layer costs time while zooming.
   */
  private substitutes(visible: Box, current: Tile[]): Tile[] {
    if (this.isCovered(visible, this.tileScale, current.length)) return [];
    const levels = new Map<number, Tile[]>();
    for (const tile of this.tiles.values()) {
      if (tile.scale === this.tileScale || !intersects(this.tileArea(tile), visible)) continue;
      const level = levels.get(tile.scale);
      if (level) level.push(tile);
      else levels.set(tile.scale, [tile]);
    }
    const distance = (scale: number) => Math.abs(Math.log(scale / this.scale()));
    const out: Tile[] = [];
    for (const [scale, tiles] of [...levels].sort((a, b) => distance(a[0]) - distance(b[0]))) {
      out.unshift(...tiles);
      if (this.isCovered(visible, scale, tiles.length)) break;
    }
    return out;
  }

  private isCovered(visible: Box, scale: number, count: number): boolean {
    const { col0, row0, col1, row1 } = tileRange(visible, scale);
    return count >= (col1 - col0 + 1) * (row1 - row0 + 1);
  }

  private newTile(key: string, col: number, row: number): Tile {
    const ctx = this.newLayer();
    const tile: Tile = {
      canvas: ctx.canvas,
      ctx,
      ink: null,
      col,
      row,
      scale: this.tileScale,
      dirty: true,
      lastUsed: this.clock,
    };
    this.tiles.set(key, tile);
    return tile;
  }

  private newLayer(): CanvasRenderingContext2D {
    const canvas = document.createElement('canvas');
    canvas.width = TILE;
    canvas.height = TILE;
    return context(canvas);
  }

  /** Prepare drawing in document coordinates, inside of the document. Ends with restore(). */
  private begin(ctx: CanvasRenderingContext2D, tile: Tile): Box {
    const { scale } = tile;
    ctx.setTransform(scale, 0, 0, scale, -tile.col * TILE, -tile.row * TILE);
    ctx.save();
    const area = this.tileArea(tile);
    const inside: Box = {
      x0: Math.max(area.x0, this.bounds.x0),
      y0: Math.max(area.y0, this.bounds.y0),
      x1: Math.min(area.x1, this.bounds.x1),
      y1: Math.min(area.y1, this.bounds.y1),
    };
    ctx.beginPath();
    ctx.rect(inside.x0, inside.y0, inside.x1 - inside.x0, inside.y1 - inside.y0);
    ctx.clip();
    return inside;
  }

  private drawTile(tile: Tile): Tile {
    for (const ctx of [tile.ctx, tile.ink]) {
      ctx?.setTransform(1, 0, 0, 1, 0, 0);
      ctx?.clearRect(0, 0, TILE, TILE);
    }
    const area = this.tileArea(tile);
    const inside = this.begin(tile.ctx, tile);
    drawBackground(tile.ctx, this.config, inside, tile.scale / this.dpr);
    const keys = [...this.engine.strokes_in(area.x0, area.y0, area.x1, area.y1)];
    const ink = keys.filter((key) => !this.engine.is_below_ink(key));
    for (const key of keys.slice(0, keys.length - ink.length)) this.drawStroke(tile.ctx, key, area);
    tile.ctx.restore();
    if (ink.length > 0) {
      const ctx = (tile.ink ??= this.newLayer());
      this.begin(ctx, tile);
      for (const key of ink) this.drawStroke(ctx, key, area);
      ctx.restore();
    }
    tile.dirty = false;
    return tile;
  }

  private drawStroke(ctx: Ctx, key: bigint, area: Box): void {
    if (this.engine.stroke_kind(key) !== StrokeKind.Commands) {
      this.resources.draw(ctx, key);
      return;
    }
    let list = this.lists.get(key);
    if (!list) {
      list = decode(this.engine.stroke_commands(key));
      this.lists.set(key, list);
    }
    replay(ctx, list, area);
  }

  private evict(): void {
    if (this.tiles.size <= MAX_TILES) return;
    const oldest = [...this.tiles].sort((a, b) => a[1].lastUsed - b[1].lastUsed);
    for (const [key, tile] of oldest.slice(0, this.tiles.size - MAX_TILES)) {
      if (tile.lastUsed === this.clock) break;
      // Frees the memory now instead of at the next garbage collection
      tile.canvas.width = 0;
      if (tile.ink) tile.ink.canvas.width = 0;
      this.tiles.delete(key);
    }
  }
}
