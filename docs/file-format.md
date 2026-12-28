# .rnote file format

This document describes the `.rnote` format of the upstream desktop sources in `crates/` (Rnote 0.14.2). The shared engine in `engine/crates/ink-engine` reads and writes the same format; checked details are in `docs/web/VERIFIED_FINDINGS.md`.

It covers the `.rnote` container and the serialized
engine snapshot schema used by current versions. It also describes the
versioned migration chain for older files.

## Container format

The `.rnote` file is a gzip-compressed JSON document.

- Compression: gzip (RFC 1952).
- Top-level JSON object fields:
  - `version`: SemVer string (`semver::Version`).
  - `data`: JSON payload for the current or older file format version.

Upstream implementation: `crates/rnote-engine/src/fileformats/rnoteformat/mod.rs`. The shared engine implements the same format in `engine/crates/ink-engine/src/fileformats/rnoteformat/mod.rs`.

### Wrapper schema

```json
{
  "version": "0.14.2",
  "data": { ... }
}
```

The Rust struct is named `RnotefileWrapper` and annotated with
`#[serde(rename = "rnotefile_wrapper")]`, but that name is not a key in
the file. The `version` and `data` fields are at the root.

## Current format

The latest format is `RnoteFileMaj0Min13`, referred to as `RnoteFile`.

Path: `crates/rnote-engine/src/fileformats/rnoteformat/maj0min13.rs`.

```json
{
  "engine_snapshot": { ... }
}
```

The `engine_snapshot` value is stored as an `ijson::IValue` and
deserialized into `EngineSnapshot` on load.

Engine snapshot schema is described in `docs/engine.md` and in
`crates/rnote-engine/src/engine/snapshot.rs`.

## Migration chain

Older file versions are loaded by deserializing into versioned structs
and then converting to the latest format:

Chain (oldest to newest):

- `maj0min5patch8` -> `maj0min5patch9` -> `maj0min6` -> `maj0min9` -> `maj0min13`

Loader logic: `crates/rnote-engine/src/fileformats/rnoteformat/mod.rs`.

### Version routing

The loader checks `version` against these ranges:

- `>=0.13.0` -> `RnoteFileMaj0Min13` directly.
- `>=0.9.0` -> `RnoteFileMaj0Min9`, then `TryFrom` to `Maj0Min13`.
- `>=0.5.10` -> `RnoteFileMaj0Min6`, then to `Maj0Min9`, then to `Maj0Min13`.
- `>=0.5.9` -> `RnoteFileMaj0Min5Patch9`, then to `Maj0Min6`, `Maj0Min9`, `Maj0Min13`.
- `>=0.5.0` -> `RnoteFileMaj0Min5Patch8`, then to `Maj0Min5Patch9`, `Maj0Min6`, `Maj0Min9`, `Maj0Min13`.

### Migration details

#### 0.5.8 -> 0.5.9: pen path schema change

File: `crates/rnote-engine/src/fileformats/rnoteformat/maj0min5patch9.rs`.

Brush strokes stored a path as a list of segments where each segment
carried an explicit start element. The migration transforms into the
newer `PenPath` shape:

- Old: `PenPathMaj0Min5Patch8(Vec<SegmentMaj0Min5Patch8>)`.
- New: `PenPath` with `start` element and `segments` list.

Segment mapping (roughly):

- `dot` -> `lineto` with end element.
- `line` -> `lineto` with end element (start is used only once to
  create the path `start`).
- `quadbez` -> `quadbezto` with control point and end.
- `cubbez` -> `cubbezto` with control points and end.

Reference: `crates/rnote-engine/src/fileformats/rnoteformat/maj0min5patch8.rs`,
`crates/rnote-engine/src/fileformats/rnoteformat/maj0min5patch9.rs`.

#### 0.5.9 -> 0.6.0: engine snapshot consolidation

File: `crates/rnote-engine/src/fileformats/rnoteformat/maj0min6.rs`.

Previously, the file stored `document` and `store_snapshot` separately.
This migration builds a new `engine_snapshot` object with:

- `document` from the old `document` field.
- `stroke_components`, `chrono_components`, `chrono_counter` extracted
  out of the old `store_snapshot`.

#### 0.6.0 -> 0.9.0: camera added

File: `crates/rnote-engine/src/fileformats/rnoteformat/maj0min9.rs`.

Adds a default `camera` value to the `engine_snapshot`.

#### 0.9.0 -> 0.13.0: document config structure

File: `crates/rnote-engine/src/fileformats/rnoteformat/maj0min13.rs`.

Moves `document.format`, `document.background`, and `document.layout`
into `document.config` and drops `document.snap_positions` (which
becomes a global engine config in newer versions).

## Serialization precision

Many floats are rounded on serialization to reduce noise and file size.
The following helper modules are used (see
`crates/rnote-compose/src/serialize.rs`):

- `f64_dp3`: rounds `f64` to 3 decimal places.
- `na_vector2_f64_dp3`: rounds `na::Vector2<f64>` components to 3 dp.
- `na_affine2_f64_dp3`: rounds affine matrix entries to 3 dp.
- `sliceu8_base64`: base64 encoding for raw bytes.

This impacts fields such as:

- Document dimensions (`Document`, `Format`).
- Pen paths (`Element.pos`, Bezier control points, etc.).
- Transforms (`Transform.affine`).
- Colors (`Color` channels).
- Images stored as `glib::Bytes` (base64).

Porting guidance: use the same rounding when emitting `.rnote` files to
avoid diff noise and to match equality assumptions in code.
