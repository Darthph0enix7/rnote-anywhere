# Rnote JSON Schema Reference

This document describes the `.rnote` JSON schema of the upstream desktop sources in `crates/` (Rnote 0.14.2). The shared engine writes the same format; checked corrections are in `docs/web/VERIFIED_FINDINGS.md`.

Concrete JSON examples for every serialized type in an `.rnote` file.
All floats are rounded to 3 decimal places on serialization.

> **File container**: `.rnote` = gzip-compressed JSON.
> The top level has `version` and `data`; the file struct is `RnoteFileMaj0Min13` (see [file-format.md](file-format.md)).

---

## Table of Contents

1. [Top-Level Wrapper](#top-level-wrapper)
2. [EngineSnapshot](#enginesnapshot)
3. [Document](#document)
4. [DocumentConfig](#documentconfig)
5. [Format](#format)
6. [Background](#background)
7. [Layout](#layout)
8. [Camera](#camera)
9. [Stroke (enum)](#stroke-enum)
10. [BrushStroke](#brushstroke)
11. [ShapeStroke](#shapestroke)
12. [TextStroke](#textstroke)
13. [VectorImage](#vectorimage)
14. [BitmapImage](#bitmapimage)
15. [Style (enum)](#style-enum)
16. [SmoothOptions](#smoothoptions)
17. [RoughOptions](#roughoptions)
18. [TexturedOptions](#texturedoptions)
19. [PenPath](#penpath)
20. [Element](#element)
21. [Segment (enum)](#segment-enum)
22. [Shape (enum)](#shape-enum)
23. [Line](#line)
24. [Arrow](#arrow)
25. [Rectangle](#rectangle)
26. [Ellipse](#ellipse)
27. [QuadraticBezier](#quadraticbezier)
28. [CubicBezier](#cubicbezier)
29. [Polyline](#polyline)
30. [Polygon](#polygon)
31. [Transform](#transform)
32. [Color](#color)
33. [Image](#image)
34. [ChronoComponent](#chronocomponent)
35. [StrokeLayer (enum)](#strokelayer-enum)
36. [Enums Quick Reference](#enums-quick-reference)
37. [Serialization Helpers](#serialization-helpers)

---

## Top-Level Wrapper

Source: `crates/rnote-engine/src/fileformats/rnoteformat/maj0min13.rs` and `mod.rs`

The top level has `version` and `data`. `RnotefileWrapper` is only the serde name of the struct, not a key in the file.

```jsonc
{
  "version": "0.14.2",     // SemVer string identifying the format version
  "data": {
    "engine_snapshot": { /* EngineSnapshot */ }
  }
}
```

Previous versions: `maj0min5patch8`, `maj0min5patch9`, `maj0min6`, `maj0min9`.
Migration is applied automatically on load.

---

## EngineSnapshot

Source: `crates/rnote-engine/src/engine/snapshot.rs:21-34`

```jsonc
{
  "document": { /* Document */ },
  "camera": { /* Camera */ },
  "stroke_components": {
    // SlotMap<StrokeKey, Stroke> - keys are opaque slot-map IDs
    // Serialized as an array of [key, value] pairs by slotmap
    // Each value is a Stroke enum
  },
  "chrono_components": {
    // SecondaryMap<StrokeKey, ChronoComponent>
    // Same key space as stroke_components
  },
  "chrono_counter": 42  // u32, monotonically increasing
}
```

### SlotMap serialization note

`slotmap::SlotMap` serializes as a JSON array of entries. Each `StrokeKey` is serialized as an integer pair (version + index). The exact format depends on `slotmap`'s serde implementation. When deserializing, the keys are reconstructed from the serialized data.

---

## Document

Source: `crates/rnote-engine/src/document/mod.rs:24-37`

```jsonc
{
  "config": { /* DocumentConfig */ },
  "x": 0.0,        // f64, dp3 - document origin x
  "y": 0.0,        // f64, dp3 - document origin y
  "width": 1123.0,  // f64, dp3 - document width in px
  "height": 1587.0  // f64, dp3 - document height in px
}
```

**Defaults**: `x=0, y=0, width=1123 (A3 portrait @ 96dpi), height=1587`.

---

## DocumentConfig

Source: `crates/rnote-engine/src/document/config.rs:5-14`

```jsonc
{
  "format": { /* Format */ },
  "background": { /* Background */ },
  "layout": "infinite"  // Layout enum string
}
```

**Alias**: `layout` field also accepts `"expand_mode"` (legacy).

---

## Format

Source: `crates/rnote-engine/src/document/format.rs:152-169`

```jsonc
{
  "width": 1123.0,           // f64, dp3 - page width in px (default 1123 = A3 portrait)
  "height": 1587.0,          // f64, dp3 - page height in px (default 1587)
  "dpi": 96.0,               // f64, dp3 - dots per inch (default 96)
  "orientation": "portrait",  // "portrait" | "landscape"
  "border_color": { /* Color */ },  // default: GNOME_BRIGHTS[2] = #DEDDDA
  "show_borders": true,       // bool
  "show_origin_indicator": true  // bool
}
```

**Constraints**: width [1.0, 30000.0], height [1.0, 30000.0], dpi [1.0, 5000.0].

---

## Background

Source: `crates/rnote-engine/src/document/background.rs:335-349`

```jsonc
{
  "color": { "r": 1.0, "g": 1.0, "b": 1.0, "a": 1.0 },  // Color - bg fill
  "pattern": "dots",  // PatternStyle enum
  "pattern_size": [32.0, 32.0],  // na::Vector2<f64>, dp3
  "pattern_color": { "r": 0.8, "g": 0.9, "b": 1.0, "a": 1.0 }  // Color
}
```

### PatternStyle

| Value | Description |
|---|---|
| `"none"` | No pattern |
| `"lines"` | Horizontal lines |
| `"grid"` | Grid lines |
| `"dots"` | Dot pattern (default) |
| `"isometric_grid"` | Isometric grid |
| `"isometric_dots"` | Isometric dot pattern |

---

## Layout

Source: `crates/rnote-engine/src/document/layout.rs:19-28`

| Value | Alias | Description |
|---|---|---|
| `"fixed_size"` | - | Fixed page size |
| `"continuous_vertical"` | `"endless_vertical"` | Continuous vertical scroll |
| `"semi_infinite"` | - | Extends right and down |
| `"infinite"` | - | Extends in all directions (default) |

---

## Camera

Source: `crates/rnote-engine/src/camera.rs:25-49`

```jsonc
{
  "offset": [96.0, 96.0],   // na::Vector2<f64> - viewport offset in surface coords
  "size": [800.0, 600.0],    // na::Vector2<f64> - viewport size in surface coords
  "zoom": 1.0                // f64 - permanent zoom level [0.2, 6.0]
}
```

**Skipped fields** (not serialized): `temporary_zoom`, `scale_factor`, `zoom_task_handle`.

---

## Stroke (enum)

Source: `crates/rnote-engine/src/strokes/stroke.rs:26-39`

Tagged enum - the variant name is the JSON key:

```jsonc
// Variant 1: BrushStroke
{ "brushstroke": { /* BrushStroke */ } }

// Variant 2: ShapeStroke
{ "shapestroke": { /* ShapeStroke */ } }

// Variant 3: TextStroke
{ "textstroke": { /* TextStroke */ } }

// Variant 4: VectorImage
{ "vectorimage": { /* VectorImage */ } }

// Variant 5: BitmapImage
{ "bitmapimage": { /* BitmapImage */ } }
```

---

## BrushStroke

Source: `crates/rnote-engine/src/strokes/brushstroke.rs:17-27`

```jsonc
{
  "path": { /* PenPath */ },
  "style": { /* Style enum */ }
}
```

**Skipped**: `hitboxes` (computed at runtime).

---

## ShapeStroke

Source: `crates/rnote-engine/src/strokes/shapestroke.rs:13-23`

```jsonc
{
  "shape": { /* Shape enum */ },
  "style": { /* Style enum */ }
}
```

**Skipped**: `hitboxes`.

---

## TextStroke

Source: `crates/rnote-engine/src/strokes/textstroke.rs:431-443`

```jsonc
{
  "text": "Hello, world!",
  "transform": { /* Transform */ },
  "text_style": { /* TextStyle */ }
}
```

### TextStyle

Source: `crates/rnote-engine/src/strokes/textstroke.rs:181-201`

```jsonc
{
  "font_family": "serif",        // string (default "serif")
  "font_size": 32.0,             // f64 [1.0, 512.0]
  "font_weight": 500,            // u16 (500 = normal, 700 = bold)
  "font_style": "regular",       // "regular" | "italic"
  "color": { "r": 0.0, "g": 0.0, "b": 0.0, "a": 1.0 },  // Color
  "max_width": null,              // Option<f64> - null = no wrapping
  "alignment": "start",          // "start" | "center" | "end" | "fill"
  "ranged_text_attributes": [    // array of RangedTextAttribute
    {
      "range": { "start": 0, "end": 5 },
      "attribute": { "font_weight": 700 }  // TextAttribute enum
    }
  ]
}
```

### TextAttribute (enum)

```jsonc
{ "font_family": "monospace" }
{ "font_size": 24.0 }
{ "font_weight": 700 }
{ "text_color": { "r": 1.0, "g": 0.0, "b": 0.0, "a": 1.0 } }
{ "font_style": "italic" }
{ "underline": true }
{ "strikethrough": true }
```

### TextAlignment

| Value | Maps to |
|---|---|
| `"start"` | Left-aligned |
| `"center"` | Centered |
| `"end"` | Right-aligned |
| `"fill"` | Justified |

---

## VectorImage

Source: `crates/rnote-engine/src/strokes/vectorimage.rs:24-36`

```jsonc
{
  "svg_data": "<svg>...</svg>",            // string - raw SVG content
  "intrinsic_size": [200.0, 150.0],         // na::Vector2<f64>, dp3
  "rectangle": { /* Rectangle */ }          // placement rectangle
}
```

---

## BitmapImage

Source: `crates/rnote-engine/src/strokes/bitmapimage.rs:22-33`

```jsonc
{
  "image": { /* Image */ },        // bitmap pixel data
  "rectangle": { /* Rectangle */ }  // placement rectangle
}
```

---

## Style (enum)

Source: `crates/rnote-compose/src/style/mod.rs:27-40`

Tagged enum:

```jsonc
// Smooth style
{ "smooth": { /* SmoothOptions */ } }

// Rough style
{ "rough": { /* RoughOptions */ } }

// Textured style
{ "textured": { /* TexturedOptions */ } }
```

---

## SmoothOptions

Source: `crates/rnote-compose/src/style/smooth/smoothoptions.rs:13-37`

```jsonc
{
  "stroke_width": 2.0,       // f64, dp3
  "stroke_color": { "r": 0.0, "g": 0.0, "b": 0.0, "a": 1.0 },  // Option<Color> - null = no stroke
  "fill_color": null,          // Option<Color> - null = no fill
  "pressure_curve": "linear",  // PressureCurve enum
  "line_style": "solid",       // LineStyle enum
  "line_cap": "straight"       // LineCap enum
}
```

**Skipped**: `piet_stroke_style` (computed at runtime from the other fields).

### PressureCurve

| Value | Effect on width |
|---|---|
| `"const"` | width (constant, ignores pressure) |
| `"linear"` | width * pressure (default) |
| `"sqrt"` | width * sqrt(pressure) |
| `"cbrt"` | width * cbrt(pressure) |
| `"pow2"` | width * pressure^2 |
| `"pow3"` | width * pressure^3 |

### LineStyle

| Value | Description |
|---|---|
| `"solid"` | Solid line (default) |
| `"dotted"` | Dotted (requires rounded line cap) |
| `"dashed_narrow"` | Narrow dashes |
| `"dashed_equidistant"` | Equal dash/gap |
| `"dashed_wide"` | Wide gaps between dashes |

### LineCap

| Value | Maps to |
|---|---|
| `"straight"` | Butt cap (default) |
| `"rounded"` | Round cap |

---

## RoughOptions

Source: `crates/rnote-compose/src/style/rough/roughoptions.rs:7-28`

```jsonc
{
  "stroke_color": { "r": 0.0, "g": 0.0, "b": 0.0, "a": 1.0 },  // Option<Color>
  "stroke_width": 2.4,        // f64, dp3
  "fill_color": null,          // Option<Color>
  "fill_style": "hachure",     // FillStyle enum
  "hachure_angle": -0.716,     // f64, dp3 - radians (default ~-41 degrees)
  "seed": null                 // Option<u64> - null = random each time
}
```

### FillStyle

| Value | Alias | Description |
|---|---|---|
| `"solid"` | `"Hachure"` (legacy alias) | Solid fill |
| `"hachure"` | - | Hatched lines (default) |
| `"zig_zag"` | - | Zig-zag pattern |
| `"zig_zag_line"` | - | Zig-zag line |
| `"crosshatch"` | - | Cross-hatched |
| `"dots"` | - | Dot fill |
| `"dashed"` | - | Dashed fill |

---

## TexturedOptions

Source: `crates/rnote-compose/src/style/textured/texturedoptions.rs:8-29`

```jsonc
{
  "seed": null,               // Option<u64> - for reproducible textures
  "stroke_width": 6.0,         // f64, dp3
  "stroke_color": { "r": 0.0, "g": 0.0, "b": 0.0, "a": 1.0 },  // Option<Color>
  "density": 5.0,              // f64, dp3 - dots per 10x10 area [0.1, 100.0]
  "distribution": "Normal",    // TexturedDotsDistribution enum
  "pressure_curve": "linear"   // PressureCurve enum
}
```

### TexturedDotsDistribution

| Value | Description |
|---|---|
| `"Uniform"` | Uniform random distribution |
| `"Normal"` | Normal/Gaussian (default) |
| `"Exponential"` | Concentrated at outline |
| `"ReverseExponential"` | Concentrated at center |

---

## PenPath

Source: `crates/rnote-compose/src/penpath/mod.rs:17-27`

```jsonc
{
  "start": { /* Element */ },
  "segments": [
    { /* Segment enum */ },
    { /* Segment enum */ }
  ]
}
```

---

## Element

Source: `crates/rnote-compose/src/penpath/element.rs:7-16`

```jsonc
{
  "pos": [150.123, 200.456],  // na::Vector2<f64>, dp3 - position in document coords
  "pressure": 0.5             // f64, dp3 - pen pressure [0.0, 1.0]
}
```

**Default pressure**: 0.5.

---

## Segment (enum)

Source: `crates/rnote-compose/src/penpath/segment.rs:7-39`

Tagged enum:

```jsonc
// LineTo
{
  "lineto": {
    "end": { "pos": [160.0, 210.0], "pressure": 0.6 }
  }
}

// QuadBezTo (quadratic bezier)
{
  "quadbezto": {
    "cp": [155.0, 205.0],   // na::Vector2<f64>, dp3 - control point
    "end": { "pos": [160.0, 210.0], "pressure": 0.6 }
  }
}

// CubBezTo (cubic bezier)
{
  "cubbezto": {
    "cp1": [153.0, 203.0],  // na::Vector2<f64>, dp3 - first control point
    "cp2": [157.0, 207.0],  // na::Vector2<f64>, dp3 - second control point
    "end": { "pos": [160.0, 210.0], "pressure": 0.6 }
  }
}
```

**Aliases**: `"lineto"` also accepts `"line"`, `"quadbezto"` accepts `"quadbez"`, `"cubbezto"` accepts `"cubbez"`.

---

## Shape (enum)

Source: `crates/rnote-compose/src/shapes/shape.rs:10-37`

Tagged enum:

```jsonc
{ "line": { /* Line */ } }
{ "arrow": { /* Arrow */ } }
{ "rect": { /* Rectangle */ } }
{ "ellipse": { /* Ellipse */ } }
{ "quadbez": { /* QuadraticBezier */ } }
{ "cubbez": { /* CubicBezier */ } }
{ "polyline": { /* Polyline */ } }
{ "polygon": { /* Polygon */ } }
```

---

## Line

Source: `crates/rnote-compose/src/shapes/line.rs:11-21`

```jsonc
{
  "start": [100.0, 200.0],  // na::Vector2<f64>, dp3
  "end": [300.0, 400.0]     // na::Vector2<f64>, dp3
}
```

---

## Arrow

Source: `crates/rnote-compose/src/shapes/arrow.rs:28-36`

```jsonc
{
  "start": [100.0, 300.0],  // na::Vector2<f64> - base of the arrow
  "tip": [100.0, 100.0]     // na::Vector2<f64> - arrowhead tip
}
```

The arrowhead lines (lline/rline) are computed at render time from start/tip, not stored.

---

## Rectangle

Source: `crates/rnote-compose/src/shapes/rectangle.rs:10-20`

```jsonc
{
  "cuboid": {
    "half_extents": [50.0, 30.0]  // na::Vector2<f64>, dp3 - half width/height
  },
  "transform": { /* Transform */ }  // center position + rotation
}
```

The `cuboid` field uses `p2d_cuboid_dp3` serializer. `p2d::shape::Cuboid` serializes as an object with `half_extents` as a 2-element array.

---

## Ellipse

Source: `crates/rnote-compose/src/shapes/ellipse.rs:11-21`

```jsonc
{
  "radii": [80.0, 50.0],       // na::Vector2<f64>, dp3 - semi-major/minor axes
  "transform": { /* Transform */ }  // center position + rotation
}
```

---

## QuadraticBezier

```jsonc
{
  "start": [100.0, 100.0],  // na::Vector2<f64>, dp3
  "cp": [150.0, 50.0],      // na::Vector2<f64>, dp3 - control point
  "end": [200.0, 100.0]     // na::Vector2<f64>, dp3
}
```

---

## CubicBezier

```jsonc
{
  "start": [100.0, 100.0],  // na::Vector2<f64>, dp3
  "cp1": [133.0, 50.0],     // na::Vector2<f64>, dp3 - first control point
  "cp2": [166.0, 150.0],    // na::Vector2<f64>, dp3 - second control point
  "end": [200.0, 100.0]     // na::Vector2<f64>, dp3
}
```

---

## Polyline

```jsonc
{
  "path": [
    [100.0, 100.0],   // na::Vector2<f64>, dp3
    [150.0, 120.0],
    [200.0, 110.0],
    [250.0, 130.0]
  ]
}
```

---

## Polygon

```jsonc
{
  "path": [
    [100.0, 100.0],   // na::Vector2<f64>, dp3
    [200.0, 100.0],
    [200.0, 200.0],
    [100.0, 200.0]
  ]
}
```

---

## Transform

Source: `crates/rnote-compose/src/transform/mod.rs:13-19`

```jsonc
{
  "affine": {
    "matrix": {
      "data": [
        [1.0, 0.0, 0.0],   // row 0: [m00, m01, m02]
        [0.0, 1.0, 0.0],   // row 1: [m10, m11, m12]
        [0.0, 0.0, 1.0]    // row 2: [m20, m21, m22] (always [0,0,1] for affine)
      ]
    }
  }
}
```

The `affine` field is a `na::Affine2<f64>`, serialized via `na_affine2_f64_dp3`.
Nalgebra serializes `Affine2` as its inner `Matrix3` which uses column-major storage but serde outputs as a nested `"matrix" -> "data"` structure.

**Identity transform** (default):
```jsonc
{
  "affine": {
    "matrix": {
      "data": [[1.0, 0.0, 0.0], [0.0, 1.0, 0.0], [0.0, 0.0, 1.0]]
    }
  }
}
```

**Translation to (150, 200)**:
```jsonc
{
  "affine": {
    "matrix": {
      "data": [[1.0, 0.0, 150.0], [0.0, 1.0, 200.0], [0.0, 0.0, 1.0]]
    }
  }
}
```

> **Important**: nalgebra uses column-major storage internally but the serde representation may vary by nalgebra version. When implementing a parser, deserialize a known `.rnote` file to confirm the exact matrix layout. The transform maps local coordinates to document coordinates: `doc_point = affine * local_point`.

---

## Color

Source: `crates/rnote-compose/src/color.rs:29-43`

```jsonc
{
  "r": 0.0,   // f64, dp3 - red [0.0, 1.0]
  "g": 0.0,   // f64, dp3 - green [0.0, 1.0]
  "b": 0.0,   // f64, dp3 - blue [0.0, 1.0]
  "a": 1.0    // f64, dp3 - alpha [0.0, 1.0]
}
```

Color space: **sRGB** linear (not gamma-encoded). Values are clamped to [0.0, 1.0].

Common values:
| Name | JSON |
|---|---|
| Black | `{"r":0.0,"g":0.0,"b":0.0,"a":1.0}` |
| White | `{"r":1.0,"g":1.0,"b":1.0,"a":1.0}` |
| Transparent | `{"r":0.0,"g":0.0,"b":0.0,"a":0.0}` |

---

## Image

Source: `crates/rnote-engine/src/image.rs:71-91`

```jsonc
{
  "data": "iVBORw0KGgo...",   // base64-encoded raw pixel data (RGBA premultiplied)
  "rectangle": { /* Rectangle */ },  // target rect in document coords
  "pixel_width": 256,          // u32 - width in pixels
  "pixel_height": 192,         // u32 - height in pixels
  "memory_format": "R8g8b8a8Premultiplied"  // ImageMemoryFormat
}
```

The `data` field uses `glib_bytes_base64` serializer (base64 standard encoding).
The raw bytes are **RGBA 8-bit premultiplied** (4 bytes per pixel, row-major).

---

## ChronoComponent

Source: `crates/rnote-engine/src/store/chrono_comp.rs:64-71`

```jsonc
{
  "t": 42,                          // u32 - chronological counter value
  "layer": { "user_layer": 0 }     // StrokeLayer enum
}
```

---

## StrokeLayer (enum)

Source: `crates/rnote-engine/src/store/chrono_comp.rs:9-20`

```jsonc
// UserLayer (most common for normal strokes and shapes)
{ "user_layer": 0 }    // u32 sub-layer index

// Highlighter (marker/highlighter strokes)
"highlighter"

// Image layer
"image"

// Document layer (lowest z-order)
"document"
```

**Aliases**: `"UserLayer"`, `"Highlighter"`, `"Image"`, `"Document"` (legacy capitalized forms).

**Z-order** (bottom to top): `Document < Image < Highlighter < UserLayer(0) < UserLayer(1) < ...`

Within the same layer, strokes are ordered by their `t` value (chronological insertion order).

---

## Enums Quick Reference

### All enum values in one table

| Type | Variants |
|---|---|
| **Stroke** | `brushstroke`, `shapestroke`, `textstroke`, `vectorimage`, `bitmapimage` |
| **Style** | `smooth`, `rough`, `textured` |
| **Shape** | `line`, `arrow`, `rect`, `ellipse`, `quadbez`, `cubbez`, `polyline`, `polygon` |
| **Segment** | `lineto`, `quadbezto`, `cubbezto` |
| **Layout** | `fixed_size`, `continuous_vertical`, `semi_infinite`, `infinite` |
| **Orientation** | `portrait`, `landscape` |
| **PatternStyle** | `none`, `lines`, `grid`, `dots`, `isometric_grid`, `isometric_dots` |
| **PressureCurve** | `const`, `linear`, `sqrt`, `cbrt`, `pow2`, `pow3` |
| **LineStyle** | `solid`, `dotted`, `dashed_narrow`, `dashed_equidistant`, `dashed_wide` |
| **LineCap** | `straight`, `rounded` |
| **FillStyle** | `solid`, `hachure`, `zig_zag`, `zig_zag_line`, `crosshatch`, `dots`, `dashed` |
| **TexturedDotsDistribution** | `Uniform`, `Normal`, `Exponential`, `ReverseExponential` |
| **FontStyle** | `regular`, `italic` |
| **TextAlignment** | `start`, `center`, `end`, `fill` |
| **StrokeLayer** | `user_layer(u32)`, `highlighter`, `image`, `document` |
| **ImageMemoryFormat** | `R8g8b8a8Premultiplied` |

---

## Serialization Helpers

Source: `crates/rnote-compose/src/serialize.rs`

### `f64_dp3`
Rounds `f64` to 3 decimal places on serialization. Deserializes as plain `f64`.

### `na_vector2_f64_dp3`
Serializes `na::Vector2<f64>` as a 2-element JSON array `[x, y]`, each rounded to 3dp.

### `na_affine2_f64_dp3`
Serializes `na::Affine2<f64>` as its inner 3x3 matrix with values rounded to 3dp.

### `p2d_cuboid_dp3`
Serializes `p2d::shape::Cuboid` with `half_extents` rounded to 3dp.

### `sliceu8_base64` / `glib_bytes_base64`
Serializes byte arrays as standard base64-encoded strings.

---

## Full Example: Minimal .rnote Document

A minimal document with one brush stroke (a single line segment):

```jsonc
{
  "version": "0.14.2",
  "data": {
    "engine_snapshot": {
      "document": {
        "config": {
          "format": {
            "width": 1123.0,
            "height": 1587.0,
            "dpi": 96.0,
            "orientation": "portrait",
            "border_color": { "r": 0.871, "g": 0.867, "b": 0.855, "a": 1.0 },
            "show_borders": true,
            "show_origin_indicator": true
          },
          "background": {
            "color": { "r": 1.0, "g": 1.0, "b": 1.0, "a": 1.0 },
            "pattern": "dots",
            "pattern_size": [32.0, 32.0],
            "pattern_color": { "r": 0.8, "g": 0.9, "b": 1.0, "a": 1.0 }
          },
          "layout": "infinite"
        },
        "x": 0.0,
        "y": 0.0,
        "width": 1123.0,
        "height": 1587.0
      },
      "camera": {
        "offset": [-96.0, -96.0],
        "size": [800.0, 600.0],
        "zoom": 1.0
      },
      "stroke_components": [
        // slotmap entry: [key, stroke]
        [
          { "idx": 0, "version": 1 },
          {
            "brushstroke": {
              "path": {
                "start": { "pos": [100.0, 200.0], "pressure": 0.5 },
                "segments": [
                  {
                    "lineto": {
                      "end": { "pos": [300.0, 250.0], "pressure": 0.7 }
                    }
                  },
                  {
                    "cubbezto": {
                      "cp1": [320.0, 260.0],
                      "cp2": [340.0, 240.0],
                      "end": { "pos": [360.0, 250.0], "pressure": 0.6 }
                    }
                  }
                ]
              },
              "style": {
                "smooth": {
                  "stroke_width": 2.0,
                  "stroke_color": { "r": 0.0, "g": 0.0, "b": 0.0, "a": 1.0 },
                  "fill_color": null,
                  "pressure_curve": "linear",
                  "line_style": "solid",
                  "line_cap": "straight"
                }
              }
            }
          }
        ]
      ],
      "chrono_components": [
        [
          { "idx": 0, "version": 1 },
          { "t": 1, "layer": { "user_layer": 0 } }
        ]
      ],
      "chrono_counter": 1
    }
  }
}
```

> **Note**: The full example above is illustrative and leaves out image payloads. The exact `slotmap` key serialization format (`idx`/`version`) is an implementation detail of the `slotmap` crate; parse a real `.rnote` file or check `docs/web/VERIFIED_FINDINGS.md` for the checked layout.
