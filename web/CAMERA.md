# Camera & Navigation System

This document explains how the camera coordinate system, clamping, zooming, and
per-layout navigation work in the web viewer.

The implementation is based on Rnote's `Camera` struct in
`crates/rnote-engine/src/camera.rs` (416 lines), with viewer-specific additions
for centering and cursor-based zoom.

---

## Coordinate System

```
  Document space (docX, docY) — the "world" coordinates of the document
  Surface space  (scrX, scrY) — screen pixels on the HTML canvas

  Transform:   scr = doc × zoom − offset
  Inverse:     doc = (scr + offset) ÷ zoom
```

- `docPoint` is a position inside the document (e.g., pattern dot at x=96, y=96)
- `zoom` scales the document (1.0 = actual size, 2.0 = double size)
- `offset` is a **surface-space** vector representing how far the document has been panned

**Interpretation of offset:**
- `offset = (0, 0)` → doc origin (0,0) appears at screen (0,0)
- `offset = (100, 100)` → doc origin appears at screen (−100, −100) — document shifted up-left on screen
- Negative offset shifts the document down-right on screen

---

## Viewport in Document Coordinates

```
docLeft   = offset.x / zoom
docTop    = offset.y / zoom
docRight  = (offset.x + canvasWidth)  / zoom
docBottom = (offset.y + canvasHeight) / zoom
```

These define what portion of the document is currently visible on screen.

---

## Camera Clamping Per Layout

### `clampOffset(offset, camera, doc)`

Matches Rnote's `Camera::surface_mins_maxs()` + `Camera::set_offset()`.

#### Step 1: Compute Surface Bounds (`surface_mins_maxs`)

| Layout | minsX (lower) | maxsX (upper) |
|---|---|---|
| `fixed_size` / `continuous_vertical` | `doc.x × z − OVERSHOOT` | `(doc.x + doc.w) × z + OVERSHOOT` |
| `semi_infinite` | `doc.x × z − OVERSHOOT` | `(doc.x + doc.w) × z` |
| `infinite` | `−∞` | `+∞` |

Same pattern for Y axis. Key difference: `semi_infinite` has **no OVERSHOOT** on the right/bottom side.

#### Step 2: Clamp Range

```
offsetMaxsX = max(maxsX − canvasW, minsX)
offsetMaxsY = max(maxsY − canvasH, minsY)
offsetX = clamp(offsetX, minsX, offsetMaxsX)
offsetY = clamp(offsetY, minsY, offsetMaxsY)
```

When `maxsX − canvasW < minsX` (document fits horizontally):
- `offsetMaxsX = minsX`
- offset is **locked** to `minsX`
- Document anchored at origin + OVERSHOOT margin

#### Step 3: Centering Override (viewer-specific)

For `fixed_size` / `continuous_vertical` only, when the document fits on an axis:

```
offsetX = (doc.x + doc.w/2) × z − canvasW/2     ← centred
offsetY = (doc.y + doc.h/2) × z − canvasH/2
```

This differs from Rnote's native behavior (which just anchors to `mins`) — the
Rust app never centers documents. Our viewer needs centering because we use
the full window area.

### Per-Layout Behavior Summary

| Layout | Fits on axis | Overflows on axis |
|---|---|---|
| `fixed_size` | **Centred**, panning disabled | Clamped to doc bounds ± OVERSHOOT |
| `continuous_vertical` | **Centred**, panning disabled | Clamped to doc bounds ± OVERSHOOT |
| `semi_infinite` | **Anchored top-left** at (OVERSHOOT, OVERSHOOT) | Hard wall at origin (left/top). Free right/down but stops at doc edge. NO overshoot on right/bottom. |
| `infinite` | Free panning | Free panning |

### Tracing: semi_infinite Example

Document at (0,0), 3×2 pages (3369×3174 px at zoom 1.0), canvas 1680×800:

```
X axis: docW × z = 3369 > 1680 → overflows
  minsX = 0 × 1 − 96 = −96
  maxsX = 3369 × 1 = 3369           (no +OVERSHOOT on right for semi_infinite)
  offsetMaxsX = max(3369 − 1680, −96) = 1689
  offsetX in [−96, 1689]

  At offsetX = −96:  origin at screen x=96   (OVERSHOOT margin from left)
  At offsetX = 1689: doc right edge at screen x = 3369−1689 = 1680 (right edge of screen)
```

You can pan from seeing the origin left edge to seeing the document right edge,
but you can **never** pan the origin left of x=OVERSHOOT on screen. Wall. ✓

---

## Zoom Pivot (`zoomCenter`)

Rnote's native zoom does **not** pivot — it just changes `zoom` while keeping
`offset` the same, effectively zooming toward screen position (0,0) (top-left corner).

Our viewer adds cursor-based zoom pivoting for better UX:

| Layout | Document fits both axes | Document overflows |
|---|---|---|
| `fixed_size` / `continuous_vertical` | Zoom toward **viewport centre** | Zoom toward **cursor** |
| `semi_infinite` | Zoom toward **(OVERSHOOT, OVERSHOOT)** (top-left corner on screen) | Zoom toward **cursor** |
| `infinite` | Zoom toward **cursor** | Zoom toward **cursor** |

The decision uses the **old zoom** (before the zoom change) to avoid threshold
snapping. If you start zooming from a "fits" state, the pivot stays at the
anchor point until you release and zoom again from an "overflows" state.

### Zoom Formula

```
newOffset = oldOffset × scale + centre × (scale − 1)
scale = newZoom / oldZoom
```

Where `centre` is the screen point that should stay fixed during zoom.

---

## Centring Logic

Centring happens **only** at specific moments, NOT on every document change:

| Trigger | Centres? | Reason |
|---|---|---|
| Layout switch TO fixed/continuous | ✅ | New layout needs positioning |
| Format change (fixed/continuous) | ✅ | Document dimensions changed |
| Orientation change (fixed/continuous) | ✅ | Document dimensions changed |
| "Default Doc" button (fixed/continuous) | ✅ | Initial positioning |
| Window resize (fixed/continuous) | ✅ | Centring must adapt to new canvas |
| Manual "Center View" button | ✅ | Explicit user request |
| Adding/removing pages | ❌ | Camera must NOT jump — user was looking at specific content |
| Panning/zooming | ❌ | User-initiated movement |

This distinction is critical: when adding pages to `continuous_vertical`,
the camera stays put so the user's view doesn't jump. New pages appear below
and the user pan down to see them.

---

## Default Initial State

```
Camera offset: (−OVERSHOOT, −OVERSHOOT) = (−96, −96)
Camera size:   (800, 600) → resized to actual canvas on first render
Camera zoom:   1.0

Document: infinite layout, A3 format, dots pattern
```

At this offset, the document origin (0,0) appears at screen (96, 96) — a small
margin from the top-left corner. For `fixed_size` / `continuous_vertical`, the
document is immediately re-centred.

---

## Key Constants

```ts
OVERSHOOT  = 96.0     // px margin when document overflows
ZOOM_MIN   = 0.2      // 20% minimum zoom
ZOOM_MAX   = 6.0      // 600% maximum zoom
ZOOM_DEFAULT = 1.0
MIN_PATTERN_ZOOM = 0.15  // skip pattern rendering below this zoom
```

---

## Files

| File | Role |
|---|---|
| `src/engine/camera.ts` | `clampOffset`, `zoomCenter`, `surfaceMinsMaxs`, `viewport`, `docToScreen`, `screenToDoc` |
| `src/store/cameraStore.ts` | Zustand store: `panBy`, `zoomTo`, `centerOnDocument`, `resizeTo`, `reset` |
| `src/components/CanvasStage.svelte` | Canvas element with mouse/touch events, store subscriptions, redraw loop |
| `../crates/rnote-engine/src/camera.rs` | Upstream Rust implementation — the source of truth for clamping formulas |
