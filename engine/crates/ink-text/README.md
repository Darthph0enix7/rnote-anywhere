# ink-text

Text layout for the Rnote web engine, independent of browser fonts. It lays text out with
parley 0.13 (HarfRust shaping, ICU line breaking) from font bytes the platform passes in, and
draws glyph outlines as filled paths into an `ink_compose::scene::Scene`. It does not depend on
`ink-engine`.

## Public interface

```rust
use ink_compose::scene::Scene;
use ink_text::{FontDb, Generic, Layout, Point, RangedAttr, Rgba8, TextAlign, TextAttr, TextStyle};

let mut db = FontDb::new();                                  // no system fonts, no threads, no clock
db.add_font(bytes) -> AddedFont;                             // TTF/OTF bytes; invalid bytes ignored
db.add_font_with(bytes, Some(FontOverride { family, weight, italic })) -> AddedFont;
db.add_font_as(bytes, "Family", weight, italic) -> AddedFont;
db.family_names() -> Vec<String>;                            // sorted, deduplicated
db.has_family(name) -> bool;
db.set_generic(Generic::Serif | SansSerif | Monospace | Cursive | Fantasy | Emoji, &["Family"]);
db.apply_default_generics();                                 // maps serif/sans-serif/monospace/... to bundled families

let layout: Layout = ink_text::layout(
    &mut db, text, &TextStyle { font_family, font_size, font_weight, italic, color, max_width, alignment },
    &[RangedAttr { range: byte_range, attr: TextAttr::Family | Size | Weight | Italic | Color | Underline | Strikethrough }],
    max_width: Option<f64>, align: TextAlign /* Start | Center | End | Fill */,
);

layout.size() -> (f64, f64);
layout.lines() -> &[LineMetric];              // start, end (incl. trailing whitespace/newline), y, baseline, height, width
layout.grapheme_boundaries() -> Vec<usize>;
layout.snap_to_grapheme(byte) -> usize;
layout.hit_test(Point { x, y }) -> usize;     // always a grapheme boundary
layout.point_at(byte) -> Point;               // caret point on the baseline
layout.caret_at(byte) -> Caret { x, y, height, baseline, byte };
layout.grapheme_range_at(byte) -> (usize, usize);
layout.selection_rects(byte_range) -> Vec<Rect { x0, y0, x1, y1 }>;
layout.draw(&mut scene);                      // glyph outlines as fills; underlines as rectangles
layout.draw_with(&mut scene, &mut DrawCache); // reuses swash scale contexts
```

Empty text is one line of the font's line height. A trailing newline gives an empty last line.
Ranged ranges are clamped to the text and to character boundaries; later attributes win.
Unknown family names fall back to the first present bundled family (Virgil, Grape Nuts,
OpenDyslexic, TT2020 Base). With no fonts at all nothing panics: line height is font size
(0.8 above the baseline, 0.2 below), no glyphs, hit tests return boundaries at x = 0.

## Drawing

* Each glyph is a filled `kurbo::BezPath` (nonzero winding) in the run's colour, built from
  the font outline with swash, unhinted (fractional advance, like a browser). The position is
  parley's `positioned_glyphs` coordinate, which is already layout-absolute (line's inline
  start + alignment offset for x, line's baseline for y).
* Whitespace clusters never paint anything: a space has an empty outline, and tabs/other
  whitespace can map to notdef or another glyph with an outline, so their glyphs are skipped
  by cluster. Only underline and strikethrough (thin rectangles over the run) cover spaces.
* Emoji: the bundled monochrome **Noto Emoji** (static Regular 400, v3.006, OFL-1.1) draws
  emoji as ordinary filled outlines in the text colour. The `emoji` generic maps to it, and for an
  emoji cluster parley tries the text families first, then the `emoji` generic, so digits and
  punctuation stay with the text font (Noto Emoji's cmap also has `0`-`9`, `#`, `*`, `&copy;`, but
  they are only reached if the text font lacks them). Emoji sequences (variation selectors, skin
  tones, ZWJ families, flags) shape to one ligature glyph and one grapheme, so the cursor steps
  over each as a single character. A colour font (COLR/CPAL) registered by a caller has no plain
  outline and is drawn as a filled box the size of the advance (0.8 em above the baseline, 0.2
  below) in the text colour.
* Underline and strikethrough: rectangles at the font's underline/strikethrough offset and
  size, in the range colour.
* Synthetic bold and oblique: when the requested weight is more than 200 above the face's
  weight (e.g. Source Serif 4 at 700, which has no bold file), the outline is also stroked
  with round joins at 1/28 em; when italic is requested from an upright face the outline is
  sheared 14 degrees. Fontique's `synthesis()` only flags variable fonts, so static faces are
  compared through swash's font attributes. A family with a real bold face (Source Code Pro
  Bold, Source Sans 3 Bold, Source Serif 4 Italic) uses the face, no synthesis.
* Underline/strikethrough and glyph fills use the text colour of their run (range attributes).

## Comparison with Pango

Upstream draws text through piet-cairo, so Pango 1.56 is the reference. Both sides use the
same font files: `pango-compare/` is a small native binary (not part of the engine workspace)
that lays the cases in `tests/cases.json` out with piet-cairo's settings (WrapMode::WordChar,
InsertHyphens(false), absolute size, alignment mapped Left/Center/Right, justify for Fill) under
fontconfig restricted to `fonts/`.

```sh
# from the repo root, in the engine toolchain image
engine/crates/ink-text/pango-compare/run.sh engine/crates/ink-text/tests/cases.json \
    engine/crates/ink-text/pango-compare/out/pango.json
tools/engine/run.sh cargo test -p ink-text --test pango_compare -- --nocapture
```

Result of the 14 cases (run 2026-12-24): line breaks same in 11 of 14; line height equal in
every case (median ratio 1.000, range 0.857 to 1.000; the 0.857 case has one line fewer because
of the trailing-space difference below); layout width ratio median 1.000, range 0.840 to 1.032.

Remaining differences, with the cases that show them:

1. **Trailing spaces before a newline (trailing_spaces_14: 6 lines vs 7).** Pango counts
   trailing spaces in the line width, so "second line with trailing   " (148 px text + 13 px
   spaces = 161 > 160) wraps before "trailing". Parley follows CSS: preserved whitespace
   before a forced break hangs (is excluded from the width) when the line would overflow, so
   the line fits on one line. Parley's alternative `WhiteSpaceCollapse::BreakSpaces` removes
   hanging but adds break opportunities between spaces, which broke 5 other cases instead of 3.
2. **Glyph advance rounding (source_code_pro_14: 4 lines, 168 px vs 200 px; source_serif_18:
   288.8 vs 299.0).** Pango goes through cairo/FreeType with hint metrics on and rounds each
   glyph advance to whole pixels: Source Code Pro at 14 px is 8.0 px per cell (8.4 unhinted).
   HarfRust shaping (parley) uses unhinted fractional advances, so ours is 8.4 px per cell
   (5 % wider) and text fits differently. This is why the two proportional-font cases break at
   different words. Width ratio 0.840 to 1.032 across the 14 cases; 11 of 14 within 3 %.
3. **Line height and baseline match**: our line height is Pango's: each of the line's ascent
   and descent is rounded up to a whole pixel and summed (`ceil(ascent) + ceil(descent)`), and
   the baseline is `ceil(ascent)` below the line top. Parley's own CSS quantisation rounds to
   the nearest pixel and gave lines up to 1 px smaller; we set each style's line height to
   Pango's value through `LineHeight::Absolute` and report the Pango baseline.

## Fonts and licences

Font files are in `fonts/`; they are not embedded in the crate. The platform loads them and
passes the bytes to `FontDb::add_font`. Total size 5.0 MB (13 files):

| File | Family | Size | Licence | Source |
|---|---|---|---|---|
| Virgil.ttf | Virgil 3 YOFF | 80,720 | **See note** | crates/rnote-engine/data/fonts (Excalidraw Virgil) |
| GrapeNuts-Regular.ttf | Grape Nuts | 120,556 | OFL-1.1 | crates/rnote-engine/data/fonts (Google Fonts) |
| OpenDyslexic-Regular.ttf | OpenDyslexic | 216,136 | OFL-1.1 (Reserved Font Name OpenDyslexic) | crates/rnote-engine/data/fonts (antijingoist) |
| TT2020Base-Regular.ttf | TT2020Base | 163,056 | OFL-1.1 | crates/rnote-engine/data/fonts (ctrlcctrlv/TT2020) |
| SourceSerif4-Regular.ttf, SourceSerif4-It.ttf | Source Serif 4 | 261,868 + 187,808 | OFL-1.1 | adobe-fonts/source-serif release 4.005R, TTF/SourceSerif4*.ttf |
| SourceSans3-Regular.ttf, SourceSans3-Medium.ttf, SourceSans3-Bold.ttf | Source Sans 3 | 431,196 + 424,748 + 428,176 | OFL-1.1 | adobe-fonts/source-sans release 3.052R, TTF/SourceSans3-*.ttf |
| SourceCodePro-Regular.ttf, SourceCodePro-Bold.ttf | Source Code Pro | 210,312 + 206,804 | OFL-1.1 | adobe-fonts/source-code-pro release 2.042R-u/1.062R-i, TTF/SourceCodePro-*.ttf |
| NotoEmoji-Regular.ttf | Noto Emoji (monochrome) | 885,544 | OFL-1.1 | fonts.gstatic.com (Google Fonts CSS API for family `Noto+Emoji`, weight 400, static v3.006); the variable `NotoEmoji[wght].ttf` is in google/fonts/ofl/notoemoji |

**Virgil note (2026-12-24):** the file's own name table (name ID 13) says "Freeware for
personal use! For commercial license please go to https://www.yourownfont.com/" (Copyright
2011 Your Own Font Foundry). The official source, https://github.com/excalidraw/virgil ,
has a `LICENSE.md` that is SIL OFL 1.1, while its only font file `Virgil.woff2` (CFF/OTTO,
61,248 bytes) carries the **same** name-table text. Its metrics, cmap (527 entries), hmtx
and all 534 outlines are identical to the bundled TTF (hhea 886/-374/5, upem 1000). The
bundled TTF is byte-different (glyf vs CFF tables, different head timestamp) but the same
font, and is kept; the licence question is left to the lead.

Total font bytes 3,616,924 (12 files); Noto Emoji is the largest single file at 885,544
bytes (was 3,038,756 for the COLRv1 colour font). The size-adjusted variants
(`SourceSerif4Subhead-*`, `SourceSerif4Display-*`, the other Source Sans 3 weights) and the
other Source Code Pro weights were not kept. All fonts were taken from the official releases
listed above.

## Checks

```sh
tools/engine/run.sh cargo test -p ink-text                          # 38 tests: layout, drawing, Pango comparison
tools/engine/run.sh cargo test -p ink-text --release --test perf -- --nocapture --ignored
tools/engine/run.sh cargo check -p ink-text --target wasm32-unknown-unknown
tools/engine/run.sh cargo check -p ink-text --target aarch64-linux-android
```

Performance of a 2000-character text (45 lines, serif 24 px, wrap at 500 px), release build,
native x86_64 in Docker, 20 runs: layout 2.3 ms, draw into a Scene 7.2 ms, hit test / caret /
selection about 6 microseconds each. Queries are linear in the clusters of a line.

WASM size (release, opt-level z, lto fat, strip, wasm32-unknown-unknown): a probe calling
FontDb + layout + draw is 1,984,321 bytes raw / 700,710 gzip; an empty probe is 131 bytes; a
probe instantiating only the FontDb is 448,217 raw / 110,023 gzip. So shaping and outlines
(harfrust, swash, line breaking) cost roughly 1.5 MB raw / 0.6 MB gzip on top of fontique.

## Intended differences from upstream

Record in `docs/web-v2/DIVERGENCES.md`:
- Unhinted (fractional) glyph advances, so widths differ up to 5% from Pango's rounded advances.
- Trailing spaces hang (CSS) before a forced break where Pango counts them in the width.
- Colour emoji are drawn as boxes until a colour glyph renderer exists.
- Synthetic bold by stroking 1/28 em, oblique by 14 degree shear (Pango/cairo's synthetic bold
  thickness differs slightly).
