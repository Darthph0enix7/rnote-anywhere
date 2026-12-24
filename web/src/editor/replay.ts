// Turns the engine's drawing protocol into canvas calls.
// The numbers must match engine/crates/ink-engine/src/protocol.rs.

export type Ctx = CanvasRenderingContext2D | OffscreenCanvasRenderingContext2D;

export interface Box {
  x0: number;
  y0: number;
  x1: number;
  y1: number;
}

export interface DrawList {
  /** With an area, a step may leave out parts that do not touch it. */
  steps: Array<(ctx: Ctx, area?: Box) => void>;
  /** Area that is painted, or null if it is unknown because of a transform. */
  box: Box | null;
}

/** Fills with more elements than this are split into chunks that can be skipped one by one. */
const CHUNK_ELEMENTS = 256;

interface Chunk {
  path: Path2D;
  box: Box;
}

const touches = (a: Box, b: Box) => a.x0 <= b.x1 && b.x0 <= a.x1 && a.y0 <= b.y1 && b.y0 <= a.y1;

const CAPS: CanvasLineCap[] = ['butt', 'round', 'square'];
const JOINS: CanvasLineJoin[] = ['miter', 'round', 'bevel'];

export function cssColor(rgba: number): string {
  const r = (rgba >>> 24) & 255;
  const g = (rgba >>> 16) & 255;
  const b = (rgba >>> 8) & 255;
  return `rgba(${r}, ${g}, ${b}, ${(rgba & 255) / 255})`;
}

export function emptyBox(): Box {
  return { x0: Infinity, y0: Infinity, x1: -Infinity, y1: -Infinity };
}

export function decode(data: Float64Array): DrawList {
  const steps: DrawList['steps'] = [];
  const total = emptyBox();
  let known = true;
  let i = 0;
  const next = (): number => {
    const value = data[i++];
    if (value === undefined) throw new Error('drawing data ended early');
    return value;
  };

  /** Long paths are only split between subpaths, so all chunks filled at once equal the path. */
  const readChunks = (margin: number, split: boolean): Chunk[] => {
    let path = new Path2D();
    let box = emptyBox();
    let elements = 0;
    const chunks: Chunk[] = [{ path, box }];
    const point = (): [number, number] => {
      const x = next();
      const y = next();
      box.x0 = Math.min(box.x0, x - margin);
      box.y0 = Math.min(box.y0, y - margin);
      box.x1 = Math.max(box.x1, x + margin);
      box.y1 = Math.max(box.y1, y + margin);
      return [x, y];
    };
    for (let n = next(); n > 0; n--) {
      const op = next();
      if (split && op === 0 && elements >= CHUNK_ELEMENTS) {
        path = new Path2D();
        box = emptyBox();
        elements = 0;
        chunks.push({ path, box });
      }
      elements++;
      if (op === 0) path.moveTo(...point());
      else if (op === 1) path.lineTo(...point());
      else if (op === 2) path.quadraticCurveTo(...point(), ...point());
      else if (op === 3) path.bezierCurveTo(...point(), ...point(), ...point());
      else if (op === 4) path.closePath();
      else throw new Error(`unknown path element ${op}`);
    }
    for (const chunk of chunks) {
      total.x0 = Math.min(total.x0, chunk.box.x0);
      total.y0 = Math.min(total.y0, chunk.box.y0);
      total.x1 = Math.max(total.x1, chunk.box.x1);
      total.y1 = Math.max(total.y1, chunk.box.y1);
    }
    return chunks;
  };
  const readPath = (margin: number): Path2D => readChunks(margin, false)[0]!.path;

  while (i < data.length) {
    const op = next();
    if (op === 0) {
      steps.push((ctx) => ctx.save());
    } else if (op === 1) {
      steps.push((ctx) => ctx.restore());
    } else if (op === 2) {
      known = false;
      const [a, b, c, d, e, f] = [next(), next(), next(), next(), next(), next()];
      steps.push((ctx) => ctx.transform(a, b, c, d, e, f));
    } else if (op === 3) {
      const path = readPath(0);
      steps.push((ctx) => ctx.clip(path));
    } else if (op === 4) {
      const color = cssColor(next());
      const rule: CanvasFillRule = next() === 1 ? 'evenodd' : 'nonzero';
      const chunks = readChunks(0, true);
      // Inside a transform the boxes are not in document coordinates
      const placed = known;
      steps.push((ctx, area) => {
        const used = area && placed ? chunks.filter((c) => touches(c.box, area)) : chunks;
        if (used.length === 0) return;
        let path = used[0]!.path;
        if (used.length > 1) {
          // One fill for all, so that translucent ink does not get darker where chunks overlap
          path = new Path2D();
          for (const chunk of used) path.addPath(chunk.path);
        }
        ctx.fillStyle = color;
        ctx.fill(path, rule);
      });
    } else if (op === 5) {
      const color = cssColor(next());
      const width = next();
      const cap = CAPS[next()] ?? 'butt';
      const join = JOINS[next()] ?? 'miter';
      const miter = next();
      const dashOffset = next();
      const dashes = Array.from({ length: next() }, next);
      const path = readPath(width * (join === 'miter' ? miter : 1));
      steps.push((ctx) => {
        ctx.strokeStyle = color;
        ctx.lineWidth = width;
        ctx.lineCap = cap;
        ctx.lineJoin = join;
        ctx.miterLimit = miter;
        ctx.setLineDash(dashes);
        ctx.lineDashOffset = dashOffset;
        ctx.stroke(path);
      });
    } else {
      throw new Error(`unknown drawing command ${op}`);
    }
  }
  return { steps, box: known ? total : null };
}

export function replay(ctx: Ctx, list: DrawList, area?: Box): void {
  for (const step of list.steps) step(ctx, area);
}
