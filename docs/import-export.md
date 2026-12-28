# Import and export

This document describes import and export in the upstream desktop sources in `crates/` (Rnote 0.14.2). The shared engine in `engine/crates/ink-transfer` and `engine/crates/ink-export` implements the same formats for the apps.

It summarizes Rnote import/export behavior, focusing on
formats needed for a native client-side renderer/editor.

Key files:
- `crates/rnote-engine/src/engine/import.rs`
- `crates/rnote-engine/src/engine/export.rs`
- `crates/rnote-engine/src/fileformats/rnoteformat/*`
- `crates/rnote-engine/src/fileformats/xoppformat.rs`

## .rnote save/load

Save uses `Engine::save_as_rnote_bytes`:

- Takes an `EngineSnapshot`.
- Wraps it in `RnoteFile` with `engine_snapshot`.
- Serializes to JSON with top level `version` and `data`, and gzips.

Load uses `EngineSnapshot::load_from_rnote_bytes` and
`Engine::load_snapshot`.

See `docs/file-format.md` for details.

## PDF import

PDF import yields either vector or bitmap pages based on preferences:

- `PdfImportPagesType::Vector`: renders PDF pages to SVG and creates
  `VectorImage` strokes.
- `PdfImportPagesType::Bitmap`: renders PDF pages to bitmap and creates
  `BitmapImage` strokes.

Preferences are in `PdfImportPrefs`:

- `page_width_perc`: relative to document format width.
- `page_spacing`: continuous or per-page.
- `bitmap_scalefactor`.
- `adjust_document`: optionally resize document to page sizes.

Implementation: `Engine::generate_pdf_pages_from_bytes`.

## SVG and bitmap import

`Engine::generate_vectorimage_from_bytes` expects UTF-8 SVG bytes and
creates a `VectorImage` with size and transform based on resize rules.

`Engine::generate_bitmapimage_from_bytes` accepts PNG/JPEG bytes and
creates a `BitmapImage` similarly.

Resize behavior uses `ImageSizeOption::ResizeImage` and the current
document layout to fit content appropriately.

## Xournal++ import/export (.xopp)

Import:

- `EngineSnapshot::load_from_xopp_bytes` converts all pages to a single
  document coordinate space.
- Strokes are converted from Xopp formats and inserted into store.

Export:

- Document pages are split via `SplitOrder`.
- Strokes are translated into page-local coordinates.
- Shapes, text, and images that cannot be represented are exported as
  bitmap images.

See `crates/rnote-engine/src/strokes/stroke.rs` for conversion logic.

## Export formats

Document export formats:

- `Svg`, `Pdf`, `Xopp`.

Pages export formats:

- `Svg`, `Png`, `Jpeg`.

Selection export formats:

- `Svg`, `Png`, `Jpeg`.

Export uses `StrokeContent::gen_svg` and `Image::gen_with_piet` for
bitmap output.
