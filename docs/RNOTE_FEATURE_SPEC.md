# Rnote — Complete Software & Feature Specification

> **Purpose:** Exhaustive, ground-truth specification of the entire Rnote application — every feature, format, layout, pattern, brush, shape, fill, constraint, selection rule, tool, setting, shortcut, audio cue, and import/export behavior.
> **Verified against:** Upstream Rust crates (`crates/rnote-compose`, `crates/rnote-engine`, `crates/rnote-ui`, `crates/rnote-cli`) at workspace version `0.14.2`, plus documented web-port additions/divergences preserved in `docs/legacy-web/` and git tag `archive/web-v1`.

---

## 0. Where Everything Lives (Repository & Archive Map)

| Area | Location | What is there |
|---|---|---|
| **Geometry & Drawing Primitives** | `crates/rnote-compose/src/` | `PenPath`, `Element`, `Segment`, `Shape` (8 primitives), `Buildable` builders (3 pen-path + 13 shape), `Style` (`Smooth`, `Rough`, `Textured`), `Constraints`, `Color` + `GNOME_*` palettes, `Transformable`, `Shapeable`, `PenEvent`, `serialize.rs` (`f64_dp3`). |
| **Core Engine** | `crates/rnote-engine/src/` | `Engine`, `Document` (`format`, `layout`, `background`), `Camera`, `StrokeStore` ECS (`stroke`, `trash`, `selection`, `chrono`, `render`, `KeyTree`), `Pens` (`Brush`, `Shaper`, `Typewriter`, `Eraser`, `Selector`, `Tools`), `Strokes` (5 variants), `snap.rs`, `selectioncollision.rs`, `fileformats/` (`.rnote` + `.xopp`), `import.rs`, `export.rs`, `audioplayer.rs`. |
| **Bundled Engine Assets** | `crates/rnote-engine/data/` | `fonts/` (4 TTF fonts) and `sounds/` (50 WAV files for marker, brush, typewriter). |
| **Desktop UI (GTK4/libadwaita)** | `crates/rnote-ui/src/` & `crates/rnote-ui/data/` | Window shell, sidebar, overlays, pen pages, color/width pickers, settings panel, workspace browser, dialogs, GSettings schema (`app.gschema.xml.in`), `.ui` templates, `shortcuts.ui`, icons, translations. |
| **Headless CLI** | `crates/rnote-cli/src/` | `test`, `import`, `export` (`doc`, `doc-pages`, `selection`), `thumbnail`, `create`. |
| **Rust Internals Docs** | `docs/` | 12 deep-dive technical docs (`file-format.md`, `engine.md`, `store.md`, `strokes.md`, `compose.md`, `pens.md`, `rendering.md`, `import-export.md`, `ui-cli.md`, `schema-reference.md`, `web-native-notes.md`). |
| **Legacy Web Handoff Docs & Fixture** | `docs/legacy-web/` | `CONTEXT.md`, `TESTING_PLAN.md` (10 phases + 9 combination matrices), `CAMERA.md`, `notes/01..08` (lessons learned), `examples/example.rnote` (1.3 MB test note). |
| **Legacy Web Code Archive** | Git tag `archive/web-v1` | Full reversible snapshot of the prior Svelte 5 + TypeScript + Canvas2D prototype (`web/`) before workspace cleanup. |
| **Compatibility Test Fixtures** | `misc/file-tests/` | Legacy `.rnote` files (`v0-5-5`, `v0-5-13`, `v0-6-0`, `v0-9-0-test.rnote`) verified by `rnote-cli test`. |

---

## 1. Document, Page Formats, Layouts & Page Borders

### 1.1 `PredefinedFormat` Presets (`crates/rnote-engine/src/document/format.rs`)
All predefined formats store portrait dimensions in **millimeters**; `Orientation::Landscape` swaps width and height. `Custom` lets width/height be set independently.

| Variant | Serde tag | Portrait Size (mm) | 96-DPI Portrait (px) | Notes |
|---|---|---|---|---|
| `A6` | `"a6"` | `105.0 × 148.0` | `397 × 559` | |
| `A5` | `"a5"` | `148.0 × 210.0` | `559 × 794` | |
| `A4` | `"a4"` | `210.0 × 297.0` | `794 × 1123` | |
| `A3` | `"a3"` | `297.0 × 420.0` | `1123 × 1587` | **Default format** |
| `A2` | `"a2"` | `420.0 × 594.0` | `1587 × 2245` | |
| `UsLetter` | `"us_letter"` | `215.9 × 279.4` | `816 × 1056` | |
| `UsLegal` | `"us_legal"` | `215.9 × 355.6` | `816 × 1344` | |
| `Custom` | `"custom"` | User-defined | User-defined | Enables manual W/H inputs |

### 1.2 `Format`, Units, Orientation & Page Chrome
- **`MeasureUnit`:** `Px` (default), `Mm`, `Cm`. Conversion uses `AMOUNT_MM_IN_INCH = 25.4`:
  - `mm → px`: `(mm / 25.4) * dpi`; `cm → px`: `((cm * 10) / 25.4) * dpi`.
- **`Orientation`:** `Portrait` (`width <= height`, default) or `Landscape` (`width > height`). Setting width/height recomputes orientation automatically; changing DPI does **not** alter orientation or auto-convert stored pixel dimensions in `Format` (UI `settingspanel` performs unit conversion on Apply).
- **Limits & Defaults (`Format`):**
  - `width`: `1.0 ..= 30000.0` (default `1123.0`)
  - `height`: `1.0 ..= 30000.0` (default `1587.0`)
  - `dpi`: `1.0 ..= 5000.0` (default `96.0`)
  - `show_borders`: `true`
  - `border_color`: `GNOME_BRIGHTS[2]` (`#deddda`)
  - `show_origin_indicator`: `true`
- **Page Borders Rendering (`engine/rendering.rs`):**
  - When `show_borders` is enabled, pages are tiled origin-aligned (`(0, 0)`) in steps of `(format.width, format.height)` across `doc_bounds` (`split_extended_origin_aligned`), stroked at screen-constant width `1.0 / total_zoom` in `border_color`, clipped to `doc_bounds.loosened(2.0)`.
- **Origin Indicator:**
  - `17.0 × 17.0` crossing diagonal `×` centered at `(0, 0)`, stroke width `1.5` (scaled by `1.0 / total_zoom`), color `GNOME_GREENS[4]` (`#26a269`), rounded caps.
- **Document Drop Shadow (`document/mod.rs`):**
  - `SHADOW_WIDTH = 12.0`, `SHADOW_OFFSET = [4.0, 4.0]`, `SHADOW_COLOR = rgba(0, 0, 0, 0.35)`.

### 1.3 `Document` & `Layout` Modes (`document/layout.rs`, `document/mod.rs`)
`Document` has `x, y, width, height` (default `0, 0, 1123, 1587`) and `config: { format, background, layout }`.

| Layout | Serde tag (aliases) | Width behavior | Growth / Shrink Rules | Page Add / Remove |
|---|---|---|---|---|
| `FixedSize` | `"fixed_size"` | Fixed (`format.width`) | `resize_to_fit_content`: `height = ceil(max(store.calc_height(), 1) / format.height) * format.height`; **no auto-expand** during drawing. Shrinks & grows on explicit fit. | **Supported:** `add_page_fixed_size` adds `+format.height`; `remove_page_fixed_size` subtracts `-format.height` (min 1 page) and **trashes strokes below** `y + height`. |
| `ContinuousVertical` | `"continuous_vertical"` (`"endless_vertical"`) | Fixed (`format.width`) | `resize_autoexpand` & `resize_to_fit_content`: `height = store.calc_height() + format.height` (always 1 page bottom padding). Grows & shrinks automatically. | N/A |
| `SemiInfinite` | `"semi_infinite"` | Unbounded right | Origin anchored at `(0, 0)`. `expand_autoexpand` expands right/bottom to cover `viewport + 2 * format.size()`; `resize_autoexpand` also merges `content_bounds + 2 * format.size()`. **Never shrinks** below current bounds. | N/A |
| `Infinite` *(Default)* | `"infinite"` | Unbounded all sides | Expands in all 4 directions (`x, y, width, height`) to cover `viewport.extend_by(2 * format.size())` and `content_bounds.extend_by(2 * format.size())`. **Never shrinks** below current bounds. | N/A |

- **Page count (`calc_n_pages`):** `ceil(doc.width / format.width) * ceil(doc.height / format.height)`.
- **`SplitOrder`:** `RowMajor` (`horizontal-first`, default) or `ColumnMajor` (`vertical-first`).

---

## 2. Page Fillings / Background Patterns (`document/background.rs`)

### 2.1 `Background` Fields & Constants
- `color`: `Color` (default `Color::WHITE`)
- `pattern`: `PatternStyle` (default `Dots`)
- `pattern_size`: `[width, height]` in doc units (default `[32.0, 32.0]`)
- `pattern_color`: `Color` (default `rgba(0.8, 0.9, 1.0, 1.0)`)
- **Constants:** `LINE_WIDTH = 0.5`, `DOTS_WIDTH = 1.5`, `HEXAGON_HEIGHT = 2.0`, `TILE_MAX_SIZE = 128.0`, `SQRT_THREE = 1.7320508075688772`.

### 2.2 All 6 `PatternStyle` Variants

| Variant | Serde tag | Geometry & Parameters Used | UI Size Inputs |
|---|---|---|---|
| `None` | `"none"` | Solid background fill only. | W disabled, H disabled |
| `Lines` | `"lines"` | Horizontal rules spaced by `pattern_size[1]`, line width `0.5`, `y_offset = 0.25`. | W disabled, H enabled |
| `Grid` | `"grid"` | Horizontal (`pattern_size[1]`) + vertical (`pattern_size[0]`) lines, line width `0.5`. | W enabled, H enabled |
| `Dots` *(Default)* | `"dots"` | Grid of `1.5 × 1.5` rounded squares (`rx = ry = 0.5`) spaced by `[pattern_size[0], pattern_size[1]]`. | W enabled, H enabled |
| `IsometricGrid` | `"isometric_grid"` | **No horizontal lines.** Tile width `spacing * √3`, height `spacing` (`pattern_size[1]`): 2 diagonals `(0,0)→(w,h)` and `(0,h)→(w,0)` + 2 verticals at `x=0` and `x=w/2` (`±30°` triangular lattice). | W disabled, H enabled |
| `IsometricDots` | `"isometric_dots"` | Staggered hexagonal lattice of hexagons (`HEXAGON_HEIGHT = 2.0`), one at `(0,0)` and one at `(w*0.5, spacing*0.5)` where `w = spacing * √3`, `spacing = pattern_size[1]`. | W disabled, H enabled |

- **Tiling Origin:** Pattern tiles repeat in multiples of `tile_size()` anchored at document origin `(0, 0)` (note: legacy `web/` anchored at `(doc.x, doc.y)` — identical for fixed/semi-infinite, shifted only in negative-origin infinite docs).
- **`optimize_printing` / `optimize_epd` behavior:** If background `luma() > 0.5`, forces white paper and keeps `pattern_color`; if dark background (`luma() <= 0.5`), forces white paper and brightness-inverts `pattern_color`.
- **Legacy Web Extension (`pattern_width`):** Optional multiplier (`0.25×..4.0×`, default `1.0`) scaling pattern line thickness and dot radius for high-brightness displays (absent in Rust `.rnote` files → defaults to `1.0×`). Also remember: **do not** scale dot radius by `1/zoom` when zooming out, or dots merge into a solid sheet.

---

## 3. Viewport, Camera, Panning, Zoom & Containment

### 3.1 `Camera` Model (`crates/rnote-engine/src/camera.rs`)
- **Fields:** `offset: [x, y]` (default `[-96, -96]`), `size: [w, h]` (default `[800, 600]`), `zoom` (permanent, default `1.0`), `temporary_zoom` (`#[serde(skip)]`, default `1.0`), `scale_factor` (`#[serde(skip)]`, HiDPI scale). **Camera has no rotation.**
- **Constants:** `ZOOM_MIN = 0.2`, `ZOOM_MAX = 6.0`, `ZOOM_DEFAULT = 1.0`, `ZOOM_TIMEOUT = 400 ms`, `DRAG_ZOOM_MAGN_ZOOM_FACTOR = 0.005`, `ZOOM_SCROLL_STEP = 0.1`, `OVERSHOOT_HORIZONTAL = 96.0`, `OVERSHOOT_VERTICAL = 96.0`.
- **Derived Values:**
  - `total_zoom = zoom * temporary_zoom`
  - `image_scale = zoom * scale_factor` (ignores `temporary_zoom` so bitmap tiles aren't regenerated mid-zoom-gesture!)
  - `doc → screen`: `screen = doc * total_zoom - offset`
  - `screen → doc`: `doc = (screen + offset) / total_zoom`
  - `viewport()` (doc AABB): `[offset / total_zoom, (offset + size) / total_zoom]`
- **Zoom with Timeout (`zoom_w_timeout`):** Sets `temporary_zoom = target / zoom` immediately, schedules a 400 ms debounced task to commit permanent `zoom = target` and trigger high-DPI stroke image regeneration.

### 3.2 Clamping, Overshoot & Zoom Pivots per Layout
`surface_mins_maxs(doc)` in `camera.rs`:
- `FixedSize` & `ContinuousVertical`: `[doc.min * z - 96, doc.max * z + 96]` on both axes (96 px overshoot on all 4 sides).
- `SemiInfinite`: `[doc.min * z - 96, doc.max * z]` on both axes (96 px overshoot on top/left only; hard wall at right/bottom doc bounds).
- `Infinite`: `[doc.min * z, doc.max * z]` (no overshoot beyond doc bounds; `expand_autoexpand` grows doc bounds dynamically as viewport approaches edge).
- **Clamp formula:** `offset_max = max(surface_max - viewport_size, surface_min)`, then `offset.clamp(surface_min, offset_max)`.
- **Legacy Web Centering Enhancement:** When `FixedSize` or `ContinuousVertical` fits completely inside the viewport (`docSize * zoom + 2*OVERSHOOT <= canvasSize`), centering overrides clamping (`offset = docCenter * zoom - canvasCenter`) and disables panning until zoomed in past overflow; auto-centering fires only on load, layout switch, format/orientation change, window resize, or explicit Center View button — **never** on page add/remove.

### 3.3 Navigation & Edge Nudging
- **Ctrl + Scroll Zoom:** If `dy < 0`: `new_zoom = old_zoom * (1 - dy * 0.1)`; else `old_zoom / (1 + dy * 0.1)`. Keeps cursor screen point stationary: `new_offset = ((offset + screen_pt) / old_zoom) * new_zoom - screen_pt`.
- **Alt + Shift + Drag Zoom:** Drag down zooms out, up zooms in (`1 - dy * 0.005`), preserves `viewport_center`.
- **Touch Pinch Zoom:** Scales from begin zoom, preserves bounding-box center (disabled if `block_pinch_zoom` or `touch_drawing` active).
- **Pan Gestures:** Primary drag (when not drawing / scrolled window pan), Middle mouse drag, Alt + primary drag, Touch drag (when `touch_drawing` is off).
- **Edge Nudging (`camera.rs`):** During active drag near viewport edges (`NUDGE_VIEWPORT_DIST = 10.0` doc units from any edge), camera nudges by `NUDGE_AMOUNT = 20.0` surface px in 8 directions (`N`, `NE`, `E`, `SE`, `S`, `SW`, `W`, `NW`).
- **Keyboard Arrow Panning (`penholder.rs`):** Arrow keys nudge camera by `0.33 * camera.size` (`MOVE_VIEW_FACTOR = 0.33`), or `1.0 * camera.size` with `Ctrl` held.

---

## 4. Colors, Palettes & Optical Behavior (`rnote-compose/src/color.rs`, `colorpicker/`)

- **`Color` representation:** `{ r, g, b, a }` floats clamped `[0.0, 1.0]`, serialized rounded to 3 decimal places (`f64_dp3`).
- **Luminance & Color Transforms:**
  - `luma() = 0.2126*r + 0.7152*g + 0.0722*b`.
  - `FG_LUMINANCE_THRESHOLD = 0.7`.
  - `to_inverted_brightness_color()`: converts via `Okhwba`, swaps whiteness & blackness (preserves hue & alpha). Used by `Invert Color Brightness` on document/selection.
  - `to_darkest_color()`: picks whichever of `self` or `to_inverted_brightness_color()` has lower luma. Used by `optimize_printing` / `optimize_epd`.
- **GNOME Palettes (`color.rs`):** `GNOME_BLUES`, `GNOME_GREENS`, `GNOME_YELLOWS`, `GNOME_ORANGES`, `GNOME_REDS`, `GNOME_PURPLES`, `GNOME_BROWNS`, `GNOME_BRIGHTS` (`#ffffff`, `#f6f5f4`, `#deddda`, `#c0bfbc`, `#9a9996`), `GNOME_DARKS` (`#77767b`, `#5e5c64`, `#3d3846`, `#241f31`, `#000000`).
- **UI Color Picker (`RnColorPicker`):**
  - Linked **Stroke Color** pad + **Fill Color** pad + **9 editable palette swatches** (`colorpicker-color-1..9`, defaults: Black, White, Transparent, Blue 1 `#98c0f0`, Blue 5 `#1a5fb4`, Green 5 `#26a169`, Yellow 4 `#f4c111`, Orange 4 `#e56000`, Red 5 `#a41d2d`) + Custom `GtkColorDialog` (with alpha) + Okhsv label (visible when `optimize_epd` enabled or active).
  - Changing stroke color updates all stroke color configs (Marker, Solid, Textured, Shaper Smooth/Rough, Typewriter) AND updates selected strokes if Selector/Typewriter active. Changing fill color updates all fill color configs (Marker, Solid, Shaper Smooth/Rough) AND selected strokes' fill.

---

## 5. Brush Tool, Path Modeling, Pressure & Texture

### 5.1 Brush Styles & Exact Defaults (`pensconfig/brushconfig.rs`)

| Style | Serde tag | Layer | Default Width | Default Color | Default Pressure Curve | Default Line Cap | Seed |
|---|---|---|---|---|---|---|---|
| `Marker` | `"marker"` | `StrokeLayer::Highlighter` *(drawn underneath images? Note: layer order is `Document < Image < Highlighter < UserLayer(0)`)* | `12.0` | Black (`a=1.0` in Rust engine; UI/web often sets `a=0.5`) | `Const` | `Straight` (Rust) / `Rounded` (legacy web preference) | None |
| `Solid` *(Default)* | `"solid"` | `StrokeLayer::UserLayer(0)` | `2.0` | Black (`a=1.0`) | `Linear` | `Straight` (Rust) / `Rounded` (legacy web) | None |
| `Textured` | `"textured"` | `StrokeLayer::UserLayer(0)` | `6.0` | Black (`a=1.0`), `density=5.0` (`0.1..100`), `Normal` | `Linear` | N/A (Rust) / `Rounded` vs `Straight` (web `roughbristle`) | Random `u64` per stroke |

- **Width bounds:** `0.1 ..= 500.0`. Preset swatches in UI: `2.0 / 6.0 / 12.0` (GSettings) or `2.0 / 8.0 / 16.0` (code/web).
- **Brush input overshoot:** `Down` outside `document.bounds().loosened(30.0)` is ignored (`INPUT_OVERSHOOT = 30.0`).
- **Live preview nuance:** In Rust, `Marker` does not draw a separate overlay preview during drawing (`draw_on_doc` skips `Marker`) because the in-progress stroke is already inserted into `StrokeStore` on `Highlighter` layer and rendered beneath `UserLayer` strokes. `Solid`/`Textured` force preview `alpha = 1.0` until `Up`/`Cancel` if needed, or draw live on top.

### 5.2 Path Modeling Builders (`rnote-compose/src/builders/`)
1. **`Simple` (`PenPathSimpleBuilder`):** Direct `Segment::LineTo` between consecutive pointer elements.
2. **`Curved` (`PenPathCurvedBuilder`):** Buffers 4 elements and emits `Segment::CubBezTo` using Catmull-Rom (`tension = 1.0`):
   - `cp1 = p1 + (p2 - p0) / 6`, `cp2 = p2 - (p3 - p1) / 6`, `end = p2`. Falls back to `LineTo` when `|end - start| == 0` or at stroke start/end tails.
3. **`Modeled` (`PenPathModeledBuilder`, Default):** Uses `ink-stroke-modeler` (`sampling_min_output_rate = 120.0`, `stopping_distance = 0.01`, `max_iterations = 20`, `max_outputs_per_call = 200`, `stylus_state_modeler_max_input_samples = 20`), emitting `LineTo` segments plus live `prediction_buffer` during preview (dropped on `Up`).

### 5.3 Pressure Curves (`style/mod.rs`)
Applied to `stroke_width` via `Element.pressure` (`[0.0, 1.0]`, non-stylus default `0.5` in Rust / `1.0` in web mouse):
- `Const`: `w`
- `Linear` *(Default)*: `w * p`
- `Sqrt`: `w * √p`
- `Cbrt`: `w * ∛p`
- `Pow2`: `w * p²`
- `Pow3`: `w * p³`

### 5.4 Smooth Line Styles & Line Caps (`style/smooth/`)
- **`LineCap`:** `Straight` (`Butt`, default in Rust) or `Rounded` (`Round`).
- **`LineStyle`:**
  - `Solid`: `[]`
  - `Dotted`: `[0.0, 0.0]` *(forces `LineCap::Rounded`!)*
  - `DashedNarrow`: `[1.0, 0.618]` *(golden ratio)*
  - `DashedEquidistant`: `[1.0, 1.0]`
  - `DashedWide`: `[1.0, 1.618]` *(golden ratio)*
- **Dash scaling formula:** Non-dotted vectors scale by `stroke_width * e` (`e = 2.718281828...`). When `LineCap == Rounded`, odd indices (gaps) add `+ 2.0 * stroke_width` to compensate for round cap protrusion.
- **Variable-width Smooth PenPath rendering:** Subdivides segments (max 5 subsegments, max hitbox diag `15.0`), computes left/right offset contours with rounded caps, fills solid path.

### 5.5 Textured Brush — Rust Original vs Web-Evolved Engine
- **Upstream Rust (`style/textured/`):** Treats each segment as a straight rectangle `line_length × stroke_width`, places `round(area * 0.1 * density)` rotated ellipses (`radii = [1.2, 0.3] * (1 + 0.1*w) * [0.8..1.25]`, angle `±π/8`), uniform along length, lateral Y sampled from `TexturedDotsDistribution`: `Uniform`, `Normal` (`σ = halfW/3`), `Exponential`, or `ReverseExponential` (clipped, fallback uniform), using `Pcg64` with `advance_seed()` per segment. **Known issue:** heavy on Canvas2D and very slow at high densities.
- **Web-Evolved Replacement (`Heavy Oil Bristles` / `roughbristle` in `docs/legacy-web/`):**
  - 14 continuous vector bristle ribbons across `u ∈ [-1, 1]` with deterministic lateral jitter, batched into 3 `Path2D` gradient tiers (`Core` `|u|<0.35` at `0.95α`, `Mid` `0.35..0.70` at `0.86α`, `Outer` `≥0.70` at `0.78α` with `12%` edge fray skips), smooth value-noise wobble, **zero-jitter absolute arc-length resampling** (`s = 0, step, 2*step...` so existing strokes never swim while extending), and true **Filbert Round Dome** (`capOffset(u) = (1 - √(1-u²)) * min(w/2, totalArc/2.2)`) vs **Flat Chisel Straight** caps. Runs in `<0.15ms`.

---

## 6. Shaper Tool: Shapes, Filling, Ratios & Multi-Phase Builders

### 6.1 Shaper Styles, Highlight Mode & Constraints (`pensconfig/shaperconfig.rs`)
- **`ShaperStyle`:** `Smooth` (default) or `Rough`.
- **Rough defaults (`RoughOptions`):** `stroke_width = 2.4`, `stroke_color = BLACK`, `fill_color = None`, `fill_style = Hachure`, `hachure_angle = -0.715585 rad` (`-41°`), `seed = None` (random `u64` per gesture, advanced per emitted shape), `ROUGH_BOUNDS_MARGIN = 20.0`.
- **Highlight Mode:** `highlight_mode` bool (default `false`), `highlight_opacity = 0.45`. Overrides both `stroke_color` and non-transparent `fill_color` alpha on generated shapes.
- **All 7 `FillStyle` Variants (`roughoptions.rs`):** `Solid`, `Hachure` *(default)*, `ZigZag`, `ZigZagLine`, `Crosshatch`, `Dots`, `Dashed`. (Legacy web built a custom frozen-grid `drawDotsFill` to avoid rough.js dot jitter & alpha accumulation.)
- **All 5 `ConstraintRatio` Variants (`constraints.rs`):**
  - Default `Constraints`: `enabled = false`, `ratios = {OneToOne, Horizontal, Vertical}` (`ThreeToTwo` and `Golden` (`1.618`) available in UI).
  - **Ctrl key** temporarily inverts `constraints.enabled` during Shaper gestures.
  - Nearest candidate wins by Euclidean distance; `Line`, `Arrow`, `QuadBez`, `CubBez`, `Polyline`, `Polygon`, and `FociEllipse` (foci/point steps) always inject `Horizontal` + `Vertical` regardless of `enabled`.

### 6.2 `snap_positions` (`document/mod.rs`)
When `EngineConfig.snap_positions` is enabled (Snaps Shaper `Down`/`Up`, Selector Translate/Resize, Typewriter Down/Translate, VerticalSpace Down):
- Snaps to background pattern: `Lines` (Y to `pattern_size[1]`), `Grid`/`Dots` (X/Y to `pattern_size`), `IsometricGrid`/`IsometricDots` (exact cube-coordinate lattice rounding with `colW = spacing * √3`, `rowH = spacing * 0.5`).
- Independently overrides X or Y if within `DOCUMENT_SNAP_DIST = 10.0` of a page format boundary (`format.size()`).

### 6.3 All 13 `ShapeBuilderType` State Machines & 8 `Shape` Primitives

| Builder | Serde tag | Phase / Gesture Flow | Emitted `Shape`(s) |
|---|---|---|---|
| **Line** *(Default)* | `"line"` | 1-drag: `Down`→`Up`. Always H/V constrained. | `1 × Shape::Line` |
| **Arrow** | `"arrow"` | 1-drag: `Down`→`Up`. Tip length `10 * (1 + 0.18*w)`, obtuse stem angle `13π/16` (`146.25°`). | `1 × Shape::Arrow` |
| **Rectangle** | `"rectangle"` | 1-drag: `Down`→`Up`. Center `(start+end)/2`, half-extents. | `1 × Shape::Rectangle` |
| **Grid** | `"grid"` | **Rust 3-step (2 releases):** Drag 1 defines first cell (`min 2×2`), release enters `FirstCellFinished`; click+drag 2 expands `cols × rows` (capped `100 × 100`), release emits individual `Line` strokes (`(cols+1)*(rows+1)` grid). *(Legacy web made this a 2-phase single `Grid` shape with fill support.)* | `N × Shape::Line` *(Rust)* / `1 × Grid` *(Web)* |
| **CoordSystem2D** | `"coord_system_2d"` | 1-drag from `+Y` tip (`tip_y`) to `+X` tip (`tip_x`); `center = [tip_y.x, tip_x.y]`. | `4 × Shape::Line` (up/down/right/left) |
| **CoordSystem3D** | `"coord_system_3d"` | 1-drag from `+Z` tip (`tip_z`) to `+Y` tip (`tip_y`); isometric X offset `(‖center-z‖ + ‖center-y‖)/4`. | `6 × Shape::Line` |
| **QuadrantCoordSystem2D** | `"quadrant_coord_system_2d"` | 1-drag from `tip_y` to `tip_x`. | `2 × Shape::Line` (`+Y`, `+X`) |
| **Ellipse** | `"ellipse"` | 1-drag: `start` = center, `radii = |current - start|`. | `1 × Shape::Ellipse` |
| **FociEllipse** | `"foci_ellipse"` | **3-step (3 clicks/drags):** 1) place `focus_0`, 2) place `focus_1`, 3) move/drag perimeter `point` → `Ellipse::from_foci_and_point`. | `1 × Shape::Ellipse` |
| **QuadBez** | `"quadbez"` | **2-step:** 1) drag `start → cp`, 2) drag/click `end`. | `1 × Shape::QuadraticBezier` |
| **CubBez** | `"cubbez"` | **3-step:** 1) drag `start → cp1`, 2) drag `cp2`, 3) drag `end`. | `1 × Shape::CubicBezier` |
| **Polyline** | `"polyline"` | **Multi-click:** each tap appends vertex; finish by clicking within `8.0` px of last vertex/start, or pressing `Enter`/`Linefeed`/`Escape`. Open path, Butt/Bevel caps. | `1 × Shape::Polyline` |
| **Polygon** | `"polygon"` | **Multi-click:** same as Polyline, but closes path (`close_path`) and supports fill. | `1 × Shape::Polygon` |

- **Escape** with no modifiers during any Shaper build cancels immediately back to `Idle` (except Polyline/Polygon which commit on Escape).

---

## 7. Eraser & Deletion (`pens/eraser.rs`, `store/trash_comp.rs`)

- **`EraserStyle`:** `TrashCollidingStrokes` *(default)* or `SplitCollidingStrokes`.
- **Width:** `1.0 ..= 500.0` (default `12.0`). Square footprint `width × width` centered at pointer.
- **Collision & Splitting Rules:**
  - Queries only strokes intersecting current viewport (`stroke_keys_as_rendered_intersecting_bounds`).
  - **`TextStroke`, `VectorImage`, `BitmapImage` are IGNORED** by the Eraser in both modes (must be deleted via Selector).
  - **`ShapeStroke`:** Whole stroke trashed when eraser AABB intersects any shape hitbox (in both Trash and Split modes — shapes are never partially split).
  - **`BrushStroke` (Trash):** Whole stroke trashed when eraser intersects any path hitbox (loosened by `stroke_width * 0.5`).
  - **`BrushStroke` (Split):** Runs `path.hittest(eraser_bounds, stroke_width * 0.5)` to find hit segment indices; keeps prefix in original slot (or trashes original if empty) and inserts trailing slices with `len > 1` as new `BrushStroke`s on the original stroke's `StrokeLayer`.
- **Visual Cursor:** Square outline `GNOME_REDS[2]` (`a=240`, width `2/total_zoom`), fill `GNOME_REDS[0]` (`a=51` proximity, `a=160` pressed).
- **Undo:** `store.record(now)` is called once on `Up`/`Cancel` (only pushes an entry if state changed).

---

## 8. Selection, Manipulation, Containment, Displacement & Layering

### 8.1 `StrokeStore` ECS & `StrokeLayer` Z-Order (`store/mod.rs`, `chrono_comp.rs`)
- **Components per `StrokeKey`:** `stroke_components` (`Arc<Stroke>`), `trash_components` (`trashed: bool`), `selection_components` (`selected: bool`), `chrono_components` (`{ t: u32, layer: StrokeLayer }`), `render_components` (skip-serialized image/RenderNode cache), plus `KeyTree` (`rstar` R-tree over stroke bounds).
- **Ascending Layer Draw Order:** `Document < Image < Highlighter < UserLayer(0) < UserLayer(1) ...`
  - Default layers: `Brush/Shape/Text → UserLayer(0)` (except `Marker → Highlighter`); `VectorImage/BitmapImage → Image`.
  - Within a layer, strokes draw in ascending `t` order. Modifying/selecting/trashing a stroke calls `update_chrono_to_last(key)`.
- **Undo/Redo History:** `VecDeque<HistoryEntry>`, max **100 entries**, comparing `Arc::ptr_eq` across component maps + `chrono_counter`. Selection & render caches are excluded from history.

### 8.2 `SelectorStyle`, Containment & Collision (`pens/selector/`, `selectioncollision.rs`)

| SelectorStyle | Serde tag | Selection Rule |
|---|---|---|
| `Polygon` | `"polygon"` | Freehand lasso (`len >= 3`): stroke selected if AABB is contained OR all stroke hitboxes are **contained** inside the polygon. |
| `Rectangle` *(Default)* | `"rectangle"` | Drag box: stroke selected if AABB is contained OR all stroke hitboxes are **contained** inside the AABB. |
| `Single` | `"single"` (`"apiece"`) | Click point: picks topmost rendered stroke whose hitboxes contain the point (4 px radius circle indicator). |
| `IntersectingPath` | `"intersectingpath"` | Freehand open path (`len >= 3`): stroke selected if any hitbox **intersects** the `LineString`. |

- **`SelectionCollision` (`Contains` vs `Intersects`):** Used by programmatic/CLI `select_with_bounds`.
- **Shift+Click** in `ModifySelection` toggles/adds a hit stroke to the current selection. Clicking outside clears selection.

### 8.3 Manipulation (`Translate`, `Rotate`, `Resize`) & Actions
- **Translate:** Drag inside selection box; snaps `SnapCorner` (closest corner to drag point) via `document.snap_position`; threshold `1.414 / total_zoom` doc units; translates strokes + cached render images.
- **Rotate:** Drag circular handle at right midpoint (`maxs.x + 9/zoom, midY`, radius `9/zoom`); threshold `0.2°`; draws red rotation cross indicator (`#f66151`); rotates strokes around `selection_bounds.center()`. *(Note: holding `Ctrl` checks modifier in Rust selector code.)*
- **Resize:** Drag any of 4 corner square handles (`18×18 / zoom`); pivot = **opposite corner**; minimum extent `2.0 / total_zoom`; scales relative to current `selection_bounds` (self-correcting per-frame ratio); aspect-ratio locked when `resize_lock_aspectratio` or `Ctrl` (Rust) / `Shift` (web) is held.
  - **Crucial Scaling Rule:** Affine strokes (`Rectangle`, `Ellipse`, `VectorImage`, `BitmapImage`, `TextStroke`) scale their `Transform` affine matrix around pivot; `BrushStroke`/`ShapeStroke` scale stroke width by `√(sx * sy)`. Rerenders cached images when bounds scale beyond `1.5×` or `< 1/1.5×` (`RERENDER_BOUNDS_FACTOR = 1.5`).
- **Selection Actions & Keys:**
  - `Ctrl+A`: Select all rendered strokes.
  - `Ctrl+D`: Duplicate selection translated by `Stroke::IMPORT_OFFSET_DEFAULT = [32.0, 32.0]` (deselects originals, selects copies).
  - `Delete` / `BackSpace`: Trash selection.
  - `Escape`: Deselect / cancel.
  - `Invert Color Brightness`: Brightness-inverts `Brush`/`Shape`/`Text` colors (ignores images).
  - `Ctrl+C` / `Ctrl+X`: Copies/cuts selection to clipboard in 3 MIME formats simultaneously: `application/rnote-stroke-content` (JSON), `image/svg+xml`, and `image/png` (`1.8×` scale, `6.0` margin).

---

## 9. Typewriter, Utility Tools & Media Strokes

### 9.1 Typewriter (`pens/typewriter/`, `strokes/textstroke.rs`)
- **`TextStyle` Defaults:** `font_family = "serif"`, `font_size = 32.0` (`1.0..=512.0`), `font_weight = 500`, `font_style = Regular`, `color = BLACK`, `max_width = None` (new strokes use `TypewriterConfig.text_width = 600.0`), `alignment = Start` (`Start | Center | End | Fill`), `ranged_text_attributes = []`.
- **All 7 `TextAttribute`s (span-level formatting):** `FontFamily(String)`, `FontSize(f64)`, `FontWeight(u16)`, `TextColor(Color)`, `Style(FontStyle)`, `Underline(bool)`, `Strikethrough(bool)`.
- **Bundled Fonts (`crates/rnote-engine/data/fonts/`):** `GrapeNuts-Regular.ttf`, `OpenDyslexic-Regular.ttf`, `TT2020Base-Regular.ttf`, `Virgil.ttf`.
- **Interactions & Handles:**
  - Click empty canvas → `Start` caret; typing Unicode / IME text creates a `TextStroke`.
  - Click existing `TextStroke` → `Modifying` with top-left **Translate handle** (`18×18 / zoom`) and top-right **Adjust Text Width handle** (drag horizontally to change `max_width` wrapping, threshold `1.0 / total_zoom`).
  - **Double-click / Triple-click:** Selects closest word / closest line.
  - **Full keyboard editing:** Grapheme-aware `BackSpace`/`Delete` (`Ctrl` deletes word), `Enter`, `Tab`, `Arrow` / `Home` / `End` (with `Ctrl` word/doc jump and `Shift` selection), `Ctrl+A`, `Ctrl+B/I/U`, Strikethrough, Emoji picker, Reset attributes, `800ms` periodic cursor blink.

### 9.2 Utility Tools (`pens/tools/`)
1. **`VerticalSpace` *(Default Tool)*:** Click and drag vertically to displace all strokes below `start_pos_y` (snapped, `SNAP_START_POS_DIST = 10.0`, `Y_OFFSET_THRESHOLD = 0.1`). Config flags: `limit_movement_vertical_borders` (restricts horizontally to current page column `limit_x`) and `limit_movement_horizontal_borders` (restricts vertically within current page height `y_max`). Draws dashed green threshold line (`[9, 6]`), blue offset line, translucent fill.
2. **`OffsetCamera`:** Drag anywhere with primary button to pan the camera (`16×16` cursor indicator).
3. **`Zoom`:** Drag vertically to zoom smoothly around the initial press point (`0.005` per surface px, `zoom_w_timeout`, dual start/current circle indicators).
4. **`Laser`:** Draws curved red-glow (`outer 6px GNOME_REDS[1]`, `inner 1px GNOME_BRIGHTS[1]`) pointer trails using `PenPathCurvedBuilder`, fading smoothly over `FULL_FADE_DURATION = 1s` after pen lift (skipped when `optimize_epd` is on).

### 9.3 Media Strokes (`VectorImage`, `BitmapImage`, `strokes/resize.rs`)
- **`VectorImage`:** `{ svg_data, intrinsic_size, rectangle }`. Parsed & normalized via `usvg` (using bundled font DB, coords precision 3, transforms precision 8). Supports `ImageSizeOption`: `RespectOriginalSize`, `ImposeSize`, `ResizeImage`.
- **`BitmapImage`:** `{ image: { data (base64 RGBA8 premultiplied), rectangle (local aabb), pixel_width, pixel_height }, rectangle }`. Drawn with `Transform` and bilinear interpolation.
- **Border/Viewport Fitting (`calculate_resize_ratio`):** Shrinks imported/pasted images proportionally to stay inside viewport (`restrain_to_viewport`), fixed-width right page edge (`layout_fixed_width`), and/or nearest page borders (`respect_borders`), clamped `>= 1e-15`.

---

## 10. UI, Settings, Shortcuts, Workspace, Audio, File Formats & CLI

### 10.1 App Shell & Settings (`rnote-ui`)
- **Window:** Multi-tab (`AdwTabView` + `AdwTabOverview`), `AdwOverlaySplitView` collapsible sidebar (Workspace Browser + Settings Panel), `righthanded` vs left-handed mode swaps sidebar side & scrollbar corner.
- **Overlays:** Floating `RnPenPicker` (6 pen modes + Undo/Redo), `RnColorPicker`, and `RnPensSideBar` (per-pen pages + `RnStrokeWidthPicker` spin `0.1..500` + 3 quick presets). **Focus Mode** hides overlays for distraction-free writing.
- **Workspace Browser:** Persistent multi-workspace list (custom name, 51 icons, color, folder), directory navigation, human-numeric file sorting (`.rnote`, folders, `.pdf`/`.xopp`/`.svg`/`.png`/`.jpg`/`.txt`), inline rename, trash, duplicate (`" - N"`), drag-and-drop.
- **All App Settings (`app.gschema.xml.in` & `EngineConfig`):**
  - `color-scheme` (`default` / `force-light` / `force-dark`), `sidebar-show`, `righthanded`, `focus_mode`
  - `autosave` (`true`), `autosave-interval-secs` (`120` in GSettings / `30` fallback)
  - `show-scrollbars` (`false`), `inertial-scrolling` (`true`)
  - `touch-drawing` (`false`), `block-pinch-zoom` (`false`), `respect-borders` (`false`)
  - `pen_sounds` (`false` engine / `true` UI), `optimize_epd` (`false`), `snap_positions` (`false` engine / `true` UI), `visual_debug` (devel)
  - `regular-cursor` (`cursor-dot-medium`), `show-drawing-cursor` (`true`), `drawing-cursor` (`cursor-dot-small`) — 18 cursor icons (`crosshair`, `dot`, `teardrop-nw/ne/n`, `beam` × `small/medium/large`)
  - `resize-lock-aspectratio` (`false`)

### 10.2 Default Shortcuts & Gestures
- **Pen Mode Accels:** `Ctrl+1` Brush, `Ctrl+2` Shaper, `Ctrl+3` Typewriter, `Ctrl+4` Eraser, `Ctrl+5` Selector, `Ctrl+6` Tools.
- **Configurable Hardware Shortcuts (`ShortcutMode`: `Temporary | Permanent | Toggle | Disabled`):**
  - `StylusPrimaryButton` → `Eraser` (Temporary)
  - `StylusSecondaryButton` → `Selector` (Temporary)
  - `MouseSecondaryButton` → `Shaper` (Temporary)
  - `TouchTwoFingerLongPress` → `Eraser` (Toggle)
  - `KeyboardCtrlSpace` → `Tools` (Toggle)
  - `DrawingPadButton0..3` → `Brush`, `Shaper`, `Typewriter`, `Eraser` (Permanent)
- **Document & View Accels:** `Ctrl+N` New Window, `Ctrl+T` New Tab, `Ctrl+W` Close Tab, `Ctrl+O` Open, `Ctrl+S` Save, `Ctrl+Shift+S` Save As, `Ctrl+Shift+I` Import, `Ctrl+P` Print, `Ctrl+L` Clear, `Ctrl+Z` / `Ctrl+Shift+Z` Undo/Redo, `Ctrl+C/X/V` Clipboard, `Ctrl+D` Duplicate, `Ctrl+Shift+P` Snap Positions, `Ctrl+Shift+A` / `Ctrl+Shift+R` Add/Remove Page, `Ctrl+Plus/Minus/0` Zoom, `F11` Fullscreen, `Ctrl+?` Shortcuts, `F9`/`F10` Menus, `Ctrl+Shift+V` Visual Debug.

### 10.3 Audio (`audioplayer.rs`)
50 bundled WAV files:
- **Marker:** 15 randomized sounds (`marker_00..14.wav`) played on `Down`.
- **Brush (Solid/Textured):** `brush.wav` looped infinitely across 5 random seek offsets (`0, 910, 4129, 6000, 8560 ms`) with `600ms` inactivity timeout.
- **Typewriter:** 30 randomized key sounds (`typewriter_00..29.wav`), `typewriter_bell.wav` + delayed `typewriter_linefeed.wav` (`200ms`) on Enter, `typewriter_thump.wav` on navigation/modifier keys.

### 10.4 `.rnote` Format, Import/Export & CLI
- **`.rnote` Container (`fileformats/rnoteformat/`):**
  - Gzip-compressed JSON (`flate2` level 5): `{ "version": "0.14.2", "data": { "engine_snapshot": { document, camera, stroke_components, chrono_components, chrono_counter } } }`.
  - All `f64`, `Vector2`, `Affine2`, `Cuboid`, and `Color` floats round to **3 decimal places** (`f64_dp3`). Binary images encode as base64 RGBA8 premultiplied.
  - **Version Migration Chain:** `>=0.5.0` (`Maj0Min5Patch8` dot/line path) → `>=0.5.9` (`PenPath` start+segments) → `>=0.5.10` (`Maj0Min6` `engine_snapshot`) → `>=0.9.0` (`camera` added) → `>=0.13.0` (`document.config` wrapper).
- **Import Matrix:**
  - `.rnote` (tabs/load), `.xopp` (Gzip XML at 72 DPI → user DPI default `96.0`), `.pdf` (encrypted unlock dialog, page range, `Vector` SVG via `hayro_svg` or `Bitmap` PNG via `hayro` at `1.8×`, `page_width_perc` default `50%`, `Continuous` vs `OnePerDocumentPage`, `adjust_document`), `.svg`, `.png`/`.jpg`/`.jpeg` (plus `.bmp`/`.tiff` via clipboard), `.txt` (plain text).
- **Export Matrix:**
  - **Document (`DocExportPrefs`):** `PDF` *(default)*, `SVG`, `XOPP` (`72 DPI`, `[images, strokes]` layers), `with_background`, `with_pattern`, `optimize_printing`, `page_order`.
  - **Document Pages (`DocPagesExportPrefs`):** `SVG` *(default)*, `PNG`, `JPEG` (`bitmap_scalefactor=1.8`, `jpeg_quality=85`), named `"{stem} - Page {01..}.{ext}"`.
  - **Selection (`SelectionExportPrefs`):** `SVG` *(default)*, `PNG`, `JPEG` (`margin=12.0`).
  - **Thumbnail:** `256×256` PNG (CLI default, `5s` timeout).
- **CLI (`rnote-cli`):** `test`, `import` (`.xopp` → `.rnote`), `export` (`doc`, `doc-pages`, `selection`), `thumbnail`, `create`.
