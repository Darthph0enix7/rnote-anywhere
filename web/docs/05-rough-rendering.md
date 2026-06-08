# Rough Rendering & Fill Pipeline

## Non-Technical Summary

When drawing geometric shapes (Rectangle, Grid, Line), users can choose a **Rough** style. Instead of perfect, sterile computer graphics, the shapes are rendered to look like they were sketched by hand with a pen — wobbly lines, sketchy fills, with optical compensation so the rough version looks as bold as the smooth version.

**Fill styles available on rectangles and grids:**
- **Solid**: Flat fill (no sketch effect)
- **Hachure**: Parallel diagonal sketchy lines
- **Crosshatch**: Intersecting diagonal sketchy lines
- **Zig-zag** / **Zig-zag-line**: Bouncing sketchy lines
- **Dashed**: Short sketchy dashes
- **Dots**: A grid of hand-stippled dots (custom implementation)

The Rough renderer has one critical property: **shapes look identical on every render**. Resizing a rectangle doesn't make its dots "jitter" or "regenerate". This is the hardest part of the implementation and required writing a custom dot-fill algorithm.

---

## Technical Implementation

### Architecture Overview

The rough renderer lives in `src/renderers/ShapeStrokeRenderer.ts` and is exported as `renderShapeStrokeRough(ctx, shape, opts, isPreview)`. It dispatches to per-shape `draw*` helpers, each of which:

1. Sets up a Canvas2D clip region (so fills don't bleed past the shape boundary).
2. Looks up an SVG-path cache (so we don't regenerate rough.js output 60×/sec).
3. Iterates the cached `RoughPathData` array, calling `ctx.fill()` for `p.fill` paths and `ctx.stroke()` for `p.stroke` paths.
4. Renders **dots via our own custom algorithm** (never via rough.js).
5. Restores the canvas state.

**The single most important rule**: We do NOT use `rough.canvas()`. We use `rough.generator()` to get pure SVG path strings (`d` attributes) and render them with `Path2D` + `ctx.fill()`/`ctx.stroke()`. This lets us precisely control the order of drawing and separate fill from stroke.

---

### 1. The Rough Path Cache

`rough.js` does real PRNG + geometric math to generate wobbly paths. Calling `rc.rectangle()` 60 times per second during a drag is too slow. Solution: cache by a stable key.

```ts
const pathCache = new Map<string, RoughPathData>();
const PATH_CACHE_MAX = 300;

function pathCacheKey(opts, x, y, w, h): string {
  return `${opts.seed ?? 1}|${x}|${y}|${w}|${h}|${opts.fillStyle}|${opts.hachureAngle.toFixed(1)}|${opts.strokeWidth.toFixed(1)}|<strokeColor RGBA>|<fillColor RGBA>`;
}
```

**The cache key MUST include every input that affects the rough output:**
- `seed` (otherwise the same shape regenerates with a different wobbly pattern)
- `x, y, w, h` (the geometric extent — rough.js uses these for its positioning)
- `fillStyle` (hachure vs crosshatch vs dots changes the entire output)
- `hachureAngle` (e.g., 45° vs 60° hachure)
- `strokeWidth` (changes rough.js's coordinate space)
- `strokeColor` and `fillColor` as RGBA (changes the embedded color strings in output)

**LRU eviction**: When the cache hits 300 entries, delete the first-inserted (Map iteration order). Simple and fast; no need for a real LRU.

**Preview rounding trick**: While dragging (`isPreview = true`), the user is moving the mouse continuously, so `x, y, w, h` change every frame. Without intervention, every frame is a cache miss. The fix:

```ts
const kx = isPreview ? Math.round(x * 2) / 2 : x;
const ky = isPreview ? Math.round(y * 2) / 2 : y;
const kw = isPreview ? Math.round(w * 2) / 2 : w;
const kh = isPreview ? Math.round(h * 2) / 2 : h;
const key = pathCacheKey(opts, kx, ky, kw, kh);
```

Rounding coordinates to the nearest 0.5px during preview gives ~2px of cache-hit tolerance, so the wobble pattern only "snaps" when the user moves the mouse more than half a pixel. On pointerup (committed shape), we use the exact coordinates so the final shape renders at full precision.

---

### 2. The Rough Generator (per-cache-miss)

When the cache misses, we instantiate a rough.js generator with tuned options:

```ts
const rc = rough.generator({
  options: {
    roughness: 1,           // standard wobble
    bowing: 1,              // standard bow
    strokeWidth: opts.strokeWidth,
    seed: opts.seed ?? 1,
    disableMultiStroke: true,        // don't draw same line 2-3× (saves CPU)
    disableMultiStrokeFill: true,    // don't draw same hachure line 2-3×
  },
});
```

**`disableMultiStroke*` is critical for performance** — it doesn't eliminate all overlapping paths, but it stops rough.js from re-tracing lines, which is the worst source of self-overlap.

Then we ask rough.js to generate the path:

```ts
const drawOpts: Record<string, unknown> = {};
if (opts.strokeColor.a > 0.002 && opts.strokeWidth > 0.01) {
  drawOpts.stroke = rgba(opts.strokeColor);
  drawOpts.strokeWidth = opts.strokeWidth;
}
if (opts.fillColor.a > 0.002) {
  drawOpts.fill = rgba(opts.fillColor);
  drawOpts.fillStyle = roughFillStyle(opts.fillStyle);  // map 'hachure'→'hachure', 'dots'→'dots', etc.
  drawOpts.hachureAngle = opts.hachureAngle;
}
svgPaths = rc.toPaths(rc.rectangle(x, y, w, h, drawOpts)) as RoughPathData;
```

`rc.toPaths()` returns an array of `{ d: string, stroke?: string, fill?: string }`. Each path element has at most one of `stroke` or `fill` set, but it can have both for "fill + boundary line" cases. We split the rendering into two passes (fill, then stroke) to maintain z-order control.

**Style mapping** (`roughFillStyle`):
| Our FillStyle | rough.js fillStyle |
|---|---|
| `solid` | `'solid'` |
| `hachure` | `'hachure'` |
| `crosshatch` | `'cross-hatch'` |
| `zig_zag` | `'zigzag'` |
| `zig_zag_line` | `'zigzag-line'` |
| `dashed` | `'dashed'` |
| `dots` | `'dots'` (we override — see §4) |

---

### 3. The Render Order (the rule that fixes the "white overlay" bug)

This is the **most important** part. The order of operations MUST be:

```ts
ctx.save();
ctx.beginPath();
ctx.rect(x, y, w, h);
ctx.clip();                              // ← clip to the shape interior

// PASS 1: Fill paths (p.fill)
for (const p of svgPaths) {
  if (p.fill) { ctx.fillStyle = p.fill; ctx.fill(new Path2D(p.d)); }
}

// PASS 2: Custom dots (if fillStyle === 'dots') — under the outline
if (opts.fillStyle === 'dots' && opts.fillColor.a > 0.002) {
  drawDotsFill(ctx, x, y, w, h, opts);
}

// PASS 3: Stroke paths (p.stroke) — outline drawn on top
for (const p of svgPaths) {
  if (p.stroke) {
    ctx.strokeStyle = p.stroke;
    ctx.lineWidth = opts.strokeWidth * 1.8;   // optical compensation
    ctx.stroke(new Path2D(p.d));
  }
}

ctx.restore();
```

**Why this order matters:**

- **PASS 1 (fills) is clipped to the shape interior** via `ctx.rect(x,y,w,h); ctx.clip()`. So even if rough.js generates fill paths that extend slightly beyond the boundary (which it does for hachure), the clip mask cuts them off cleanly. **No white overlay, no out-of-bounds fill.**

- **PASS 2 (dots)** runs *after* fills but *before* the stroke outline, so dots are tucked neatly under the rough rectangle's wobbly border.

- **PASS 3 (strokes)** is drawn last, on top of fills and dots, so the outline always wins the z-order fight.

**DO NOT use offscreen canvases.** The previous implementation tried `drawImage(offscreenCanvas)` to bypass alpha accumulation. It failed because:
- Offscreen canvases default to a lower DPI than the main canvas, causing blur when zoomed.
- Repeated `createElement('canvas')` allocations thrash memory during a drag.
- It adds a frame of latency.

**The current `ctx.clip()` + direct render is faster, sharper, and has no memory pressure.**

---

### 4. Custom Dot Fill Algorithm (`drawDotsFill`)

**Why custom?** Rough.js's built-in dot fill generates dots from a global random sequence. Every time the rectangle is resized, rough.js regenerates the sequence from scratch with new coordinates, so dots completely "jitter" and "jump around" — visibly terrible during a drag.

**Our algorithm: project a stable grid anchored to the shape.**

```ts
function drawDotsFill(ctx, x, y, w, h, opts) {
  const gap = Math.max(4, opts.strokeWidth * 4);       // dot grid spacing
  const spacing = gap * 1.1;                            // dot center-to-center
  const baseRadius = Math.max(1, opts.strokeWidth * 0.55);
  const radiusJitter = baseRadius * 0.1;               // ±10% radius variance
  const maxRadius = baseRadius + radiusJitter;
  const jitterRadius = Math.max(0, (spacing - 2 * maxRadius) * 0.35);

  ctx.save();
  ctx.beginPath();
  ctx.rect(x, y, w, h);
  ctx.clip();                                           // clip to shape
  ctx.fillStyle = rgba(opts.fillColor);

  for (let col = 0; col <= Math.ceil(w / spacing); col++) {
    for (let row = 0; row <= Math.ceil(h / spacing); row++) {
      // Deterministic per-cell PRNG
      const h = hash2d((opts.seed ?? 1) * 2654435761, col, row);
      const rng = mulberry32(h);

      const jitterAngle = rng() * Math.PI * 2;
      const jitterDist = rng() * jitterRadius;
      const cx = x + col * spacing + spacing / 2 + Math.cos(jitterAngle) * jitterDist;
      const cy = y + row * spacing + spacing / 2 + Math.sin(jitterAngle) * jitterDist;
      if (cx < x || cx > x + w || cy < y || cy > y + h) continue;   // outside shape? skip

      const radius = baseRadius + (rng() - 0.5) * 2 * radiusJitter;
      ctx.beginPath();
      ctx.arc(cx, cy, radius, 0, Math.PI * 2);
      ctx.fill();
    }
  }
  ctx.restore();
}
```

**Key properties:**

1. **Cells are indexed by `(col, row)` relative to the shape origin `(x, y)`.** When the rectangle resizes, the *same* cells exist — new cells just become visible at the edge. Existing dots **never move**.

2. **Each cell's PRNG is seeded by `hash2d(seed, col, row)`.** The PRNG generates (a) the jitter angle, (b) the jitter distance, (c) the radius variance — all in a deterministic order. Same `seed + col + row` always produces the same dot.

3. **`mulberry32` is fast and seedable.** It's a 4-state PRNG, plenty of randomness for visual purposes, and one `mulberry32` call per cell is dirt cheap.

4. **`hash2d` is the cell-address-to-PRNG-seed function:**
   ```ts
   function hash2d(seed, x, y): number {
     let h = (seed + x * 374761393 + y * 668265263) | 0;
     h = Math.imul(h ^ (h >>> 13), 1274126177);
     return (h ^ (h >>> 16)) >>> 0;
   }
   ```
   The two large primes (374761393, 668265263) are a Knuth-style multiplicative hash. Output is well-distributed and decorrelated between adjacent cells.

5. **No alpha accumulation.** Each dot is a single `ctx.arc()` + `ctx.fill()`. No overlapping paths, no additive blending at intersections. Translucent dots work perfectly.

6. **Clipped to the shape via `ctx.rect(x,y,w,h); ctx.clip()`.** Dots near the boundary get cleanly cut off at the rect edge.

7. **Dots-under-outline rendering** (Pass 2) ensures the rough rectangle border always sits on top of any dots that would have been near the edge.

**Tuning knobs** (modify in `drawDotsFill` to adjust density/randomness):
| Knob | Default | Effect |
|---|---|---|
| `spacing = gap * 1.1` | 1.1 | Lower → denser dots, higher → sparser |
| `jitterRadius = (spacing - 2*maxRadius) * 0.35` | 0.35 | Lower → more aligned grid, higher → more random |
| `baseRadius = strokeWidth * 0.55` | 0.55 | Lower → tinier dots, higher → chunkier |
| `radiusJitter = baseRadius * 0.1` | 0.1 | Lower → uniform size, higher → varied |

---

### 5. Rough Stroke Width Compensation

`opts.strokeWidth * 1.8` — this multiplier is applied when rendering strokes.

**Why**: Rough.js lines visually read as **thinner** than smooth lines because the sketchy path weaves back and forth across the mathematical centerline. A 3px rough stroke looks like a 1.5–2px smooth stroke without compensation. We apply 1.8× to visually equalize their weight.

This applies **only to strokes** (the outline), not to fills. Hachure lines, dot radii, etc. use the raw `opts.strokeWidth` because their visual weight is already consistent.

---

### 6. The Smooth Dotted Line Caveat (rough outline workaround)

When `fillStyle === 'dots'`, we do **not** include dots in the rough.js path generation. Instead, we pass a stripped-down options object:

```ts
if (opts.fillStyle === 'dots' && opts.fillColor.a > 0.002) {
  svgPaths = rc.toPaths(
    rc.rectangle(x, y, w, h, { stroke: rgba(opts.strokeColor), strokeWidth: opts.strokeWidth }),
  ) as RoughPathData;
}
```

This asks rough.js for **just the outline** (no fill, no dots, no hachure). We then render the outline via the normal Pass 3 loop, and our custom `drawDotsFill` handles the dot pattern. The two pieces of output stay perfectly aligned because both anchor to `(x, y, w, h)`.

---

### 7. Grid Renderer: How Grids Use The Same Code

`drawRoughRectCell(x, y, w, h, opts)` is essentially `drawRoughRect` without the preview-rounding and without the explicit `ctx.save/restore` (the caller manages canvas state for the whole grid). The grid renderer:

1. Sets up the affine transform once: `ctx.transform(aff[0], aff[3], aff[1], aff[4], affine[6], affine[7])`.
2. Loops over each cell `(r, c)`, computing local coordinates:
   ```ts
   const lx = c * cSign * w - hx;
   const ly = r * rSign * hh - hy;
   drawRoughRectCell(ctx, lx, ly, w, hh, opts);
   ```
3. Each cell uses its own path cache key (different `x, y, w, h`), so cells don't share paths even though they share the same fill style.
4. The shared affine transform handles grid rotation/scale uniformly.

**Sign handling**: `cSign` and `rSign` are 1 or -1 depending on which direction the grid expanded. The renderer multiplies the loop index by the sign. (See `07-grid-and-coord-systems.md` for the full grid builder story.)

---

### 8. The Renderer Pipeline Summary

For a rough Rectangle at coordinates `(x, y)` with size `(w, h)`:

```
1. Look up svgPaths in pathCache, key = "{seed}|{x}|{y}|{w}|{h}|{fillStyle}|{angle}|{strokeW}|{strokeRGBA}|{fillRGBA}"
2. If miss: instantiate rough.generator (roughness=1, bowing=1, disableMultiStroke*=true),
            call rc.toPaths(rc.rectangle(x,y,w,h, drawOpts)),
            store in cache (LRU evict if >300).
3. ctx.save(); ctx.clip(rect(x,y,w,h)).
4. PASS 1: for each path, if p.fill → ctx.fill(Path2D(p.d)).
5. PASS 2: if fillStyle==='dots' → drawDotsFill(x,y,w,h, opts).
6. PASS 3: for each path, if p.stroke → ctx.stroke(Path2D(p.d)) with lineWidth = strokeWidth*1.8.
7. ctx.restore().
```

**For a rough Grid at affine `(a,b,c,d,tx,ty)` with `cell_half_extents=(hx,hy)`, `rows`, `cols`, `cSign`, `rSign`:**

```
1. ctx.save(); ctx.transform(a,b,c,d,tx,ty).   ← apply the grid's affine
2. For each (r,c) in 0..rows × 0..cols:
     lx = c * cSign * (hx*2) - hx
     ly = r * rSign * (hy*2) - hy
     drawRoughRectCell(lx, ly, hx*2, hy*2, opts)
3. ctx.restore().
```

Each cell is independent (its own clip region, its own cache entry, its own dots grid). The shared affine transform gives all cells the same rotation/scale.

---

## Lessons Learned, Mistakes & Android Considerations

### 1. Why we don't use offscreen canvases anymore

**Early approach**: Render rough paths to an offscreen `<canvas>` at full opacity, then `drawImage` it back to the main canvas with `globalAlpha` set. This was intended to fix "alpha accumulation" — the dark seams where overlapping hachure lines additively blended.

**Why we abandoned it**:
- Offscreen canvases inherit the main canvas's DPI but rounding errors cause 1px blur when zoomed in.
- During a 60fps drag, `document.createElement('canvas')` allocations add up.
- One frame of latency from the blit step is noticeable on high-DPI displays.
- **It was unnecessary**: the alpha-accumulation issue is mild and the user only sees it on `crosshatch` with low alpha. The clip-based render with `disableMultiStroke*` reduces it to acceptable levels.

**Current solution**: Direct `ctx.clip()` + 3-pass render (§3 above). Fast, sharp, no allocations.

**Android tip**: On Android, the same alpha-accumulation problem exists with `Canvas.drawPath()` for overlapping translucent paths. If you see dark seams, use `canvas.saveLayerAlpha(null, alpha)` and draw the fill paths at full opacity, then restore to composite the layer down. Don't use `Bitmap` allocations in the hot path.

### 2. The closing-line bug on closed rough shapes (lesson for ellipses/curves)

**Symptom**: On closed rough shapes (rectangles, ellipses, polygons), the user sees a visible line where the start point connects back to the end point. This is the rough.js-generated closing edge of the outline path.

**Why it happens**: When rough.js generates a closed outline, it returns paths that include the closing segment from end back to start. If you just render the outline naively, you get this extra line.

**For rectangles** we don't see this bug because rough.js's `rc.rectangle()` returns the four sides as separate paths, and the side that gets drawn "last" visually happens to look like a closing line anyway. But for **curves and ellipses**, the rough.js API (`rc.curve()`, `rc.arc()`) takes an open path or arc, and we have to add `Z` to close it. Adding `Z` causes rough.js to draw a straight line from the last point back to the first — which is exactly the visible closing line.

**The fix** (when implementing rough for ellipses/curves/polygons):
- For fill: pass the **closed** path to `rc.toPaths()` with `fill` only (no stroke). Fills have no visible boundary.
- For stroke: pass the **open** path (strip the trailing `Z`) to a second `rc.toPaths()` call. Open paths have no closing edge.
- Render fill first (clipped to shape interior via `ctx.clip()`), then stroke on top.

**Android tip**: `android.graphics.Path` has a `close()` method that draws a line back to the start. For sketchy fills, render the path with `Path.FillType` and a separate stroke for the outline, but construct the outline path **without** calling `close()`.

### 3. Cache key must be complete

**Symptom**: Dots/hachure pattern regenerates on every render even when nothing changed.

**Why**: A missing parameter in the cache key. For example, omitting `seed` means shapes with different seeds collide in the cache, and the wrong rough pattern is served. Omitting `hachureAngle` means rotating the angle slider doesn't change the cache key, and the same pattern persists.

**The fix**: List every parameter that affects rough.js's output. When in doubt, add it. The current `pathCacheKey` includes all 11 fields (seed, x, y, w, h, fillStyle, angle, strokeW, stroke RGBA, fill RGBA).

### 4. Dot fill is the gold standard — don't trust rough.js dots

**Symptom** (we had this in the bezier reimpl): rough.js's built-in `fillStyle: 'dots'` re-randomizes on every render. Dots visibly "jitter" during a drag and look completely different after release.

**The fix**: Always use our custom `drawDotsFill` for the dots style. Don't pass `'dots'` to rough.js's `fillStyle` (or if you must, render the rough.js dots and then overwrite them with our own).

The custom algorithm is in `drawDotsFill(ctx, x, y, w, h, opts)` and is fully deterministic per-shape. It anchors to `(x, y)` so dots move and scale with the shape. This is the gold standard — ellipse, polygon, curve implementations should all use it via the same `ctx.clip(ellipse_or_curve_path); drawDotsFill(bbox); ctx.restore()` pattern.

### 5. Multi-stroke reduction is mandatory

`disableMultiStroke: true` and `disableMultiStrokeFill: true` are **not optional**. Without them, rough.js draws each hachure line 2-3 times for visual weight, which:
- Doubles the cache size.
- Triples the render time.
- Worsens alpha accumulation (each line is drawn 3×, accumulating 3× the alpha at intersections).

Always pass them.

### 6. The 1.8× stroke compensation is fragile

`opts.strokeWidth * 1.8` is a magic number tuned by eye. It works for stroke widths 1–10px. For very thin (<0.5px) or very thick (>20px) strokes, the visual match breaks down.

**The fix** (if it ever becomes a problem): use a piecewise function like `lineWidth = strokeWidth * (1.5 + 0.3 * Math.log2(strokeWidth + 1))`, or just expose a "rough stroke weight" slider in the UI.

**Android tip**: Don't try to "fix" the optical difference by tweaking rough.js's `roughness` parameter — that just makes the lines wobblier without changing their visual weight.

---

## How to extend this to other shapes (ellipse, polygon, curve)

When implementing rough rendering for a new shape type (e.g., ellipse), the pattern is:

1. **Clip to the shape's interior** via `ctx.clip(new Path2D(closedShapeD))`. This is the universal mask that prevents fills from bleeding.

2. **Generate fill paths** via rough.js's per-shape API (`rc.arc()`, `rc.polygon()`, `rc.curve()`). Pass fill options only, no stroke. Use the standard `pathCacheKey` augmented with a shape-type prefix to avoid cache collisions with rectangles.

3. **Custom dot fill** (if `fillStyle === 'dots'`): use `drawDotsFill(ctx, bboxX, bboxY, bboxW, bboxH, opts)`. The `ctx.clip()` from step 1 will constrain the dots to the shape's actual interior, even though we ask for the AABB. **This works for ANY shape that has a closed clipping region.**

4. **Generate stroke paths** via the same rough.js API but with the open path (no `Z` for closed shapes). Use a separate cache key.

5. **Render in three passes** (fills → custom dots → strokes) with `lineWidth * 1.8` on the stroke pass.

6. **Affine handling**: if the shape has a transform matrix (ellipse, grid), wrap everything in `ctx.save(); ctx.transform(...); ... ; ctx.restore()`.

The custom `drawDotsFill` function is the **most reusable piece** — it works for any closed shape because the `ctx.clip()` handles the geometry. The rough.js calls are the only shape-specific bit.
