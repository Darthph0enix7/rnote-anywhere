//! Drawing a layout into an `ink_compose::scene::Scene`.
//!
//! Every glyph is emitted as a filled path in the run's colour, using swash to turn the font's
//! outline into a `kurbo::BezPath` in layout coordinates (y grows downward from the top of the
//! layout). Underline and strikethrough are thin rectangles.
//!
//! Emoji come from the bundled monochrome Noto Emoji (static Regular, OFL-1.1), which has plain
//! outlines, so they are drawn like any other glyph in the text colour. A colour font (COLR/CPAL)
//! registered by a caller has no plain outline: `scale_outline` returns `None` for those glyphs,
//! and they are drawn as a filled box the size of the glyph advance in the text colour, a
//! visible placeholder rather than a missing glyph. Whitespace clusters never draw.

use crate::layout::Layout;
use ink_compose::scene::Scene;
use kurbo::{BezPath, Rect, Shape};
use parley::PositionedLayoutItem;
use std::collections::HashMap;
use swash::scale::ScaleContext;
use swash::zeno::{Command as ZCommand, PathData};
use swash::{FontRef, GlyphId};

/// A cache of swash scale contexts, one per font, for repeated drawing.
///
/// `Layout::draw` builds fresh contexts on every call; a caller that draws often can pass a
/// `DrawCache` to `Layout::draw_with` to reuse them.
#[derive(Default)]
pub struct DrawCache {
    /// One scale context per font data pointer and face index.
    contexts: HashMap<(usize, usize), ScaleContext>,
}

impl core::fmt::Debug for DrawCache {
    fn fmt(&self, f: &mut core::fmt::Formatter<'_>) -> core::fmt::Result {
        f.debug_struct("DrawCache").field("fonts", &self.contexts.len()).finish()
    }
}

impl DrawCache {
    /// A new empty cache.
    pub fn new() -> Self {
        Self::default()
    }
}

impl Layout {
    /// Draws the layout at the origin of `scene`: glyph outlines as filled paths in their
    /// colour, plus underline and strikethrough.
    pub fn draw(&self, scene: &mut Scene) {
        let mut cache = DrawCache::new();
        self.draw_with(scene, &mut cache);
    }

    /// Draws the layout using a reusable swash cache.
    pub fn draw_with(&self, scene: &mut Scene, cache: &mut DrawCache) {
        for line in self.inner().lines() {
            for item in line.items() {
                let PositionedLayoutItem::GlyphRun(glyph_run) = item else {
                    continue;
                };
                let style = glyph_run.style();
                let color = style.brush;
                let run = glyph_run.run();
                let font_data = run.font();
                let font_size = run.font_size();
                let font_bytes: &[u8] = font_data.data.as_ref();
                let font_index = font_data.index as usize;
                let font_ref = FontRef::from_index(font_bytes, font_index);
                let key = (font_bytes.as_ptr() as usize, font_index);
                let ctx = cache.contexts.entry(key).or_insert_with(ScaleContext::new);
                // Synthetic bold and oblique, as Pango does for a requested weight or style no
                // face of the family provides. Fontique only suggests synthesis for variable
                // fonts, so static faces are compared by their own weight and style: a
                // requested weight more than 200 above the face's, or italic on an upright
                // face, is synthesised by stroking (bold) or shearing (italic) the outline.
                let synth = run.synthesis();
                let (face_weight, face_upright) = match font_ref {
                    Some(f) => {
                        let a = f.attributes();
                        (a.weight().0, matches!(a.style(), swash::Style::Normal))
                    }
                    None => (400, true),
                };
                let attrs = run.font_attrs();
                let embolden = synth.embolden() || attrs.weight.value() > face_weight as f32 + 200.0;
                let skew: Option<f32> = synth.skew().or_else(|| {
                    let want_italic = !matches!(attrs.style, parley::FontStyle::Normal);
                    if want_italic && face_upright {
                        Some(14.0)
                    } else {
                        None
                    }
                });
                // Glyphs of whitespace clusters never draw (a space has an empty outline, but a
                // tab or other whitespace can map to a glyph with an outline or to notdef).
                // Count them per glyph id in this run and skip that many occurrences.
                let mut whitespace_glyphs: std::collections::HashMap<u32, usize> =
                    std::collections::HashMap::new();
                for cluster in run.clusters() {
                    let tr = cluster.text_range();
                    let ws = self
                        .text()
                        .get(tr.clone())
                        .map(|s| !s.is_empty() && s.chars().all(|c| c.is_whitespace()))
                        .unwrap_or(false);
                    if ws {
                        for g in cluster.glyphs() {
                            *whitespace_glyphs.entry(g.id).or_insert(0) += 1;
                        }
                    }
                }

                // Glyph run offsets and `positioned_glyphs` are already in layout coordinates:
                // the run offset includes the line's inline start and alignment offset, and the
                // glyph baseline includes the line's block offset.
                for positioned in glyph_run.positioned_glyphs() {
                    let gid = positioned.id;
                    if let Some(n) = whitespace_glyphs.get_mut(&gid) {
                        if *n > 0 {
                            *n -= 1;
                            continue;
                        }
                    }
                    match glyph_path(ctx, font_ref, gid, font_size) {
                        Some(path) => {
                            // An outline, possibly empty (a space has an empty outline box and
                            // draws nothing).
                            if !path.is_empty() {
                                let mut transform = kurbo::Affine::translate((
                                    positioned.x as f64,
                                    positioned.y as f64,
                                ));
                                if let Some(deg) = skew {
                                    // Shear around the baseline (the glyph origin).
                                    transform = transform * kurbo::Affine::skew((deg as f64).to_radians().tan(), 0.0);
                                }
                                let placed = transform * path;
                                push_fill(scene, placed.clone(), color);
                                if embolden {
                                    // Pango's synthetic bold thickens the outline by stroking
                                    // it: budge the outline by a small width, around 1/28 em.
                                    let width = (font_size as f64) / 28.0;
                                    push_stroke(scene, placed, color, width);
                                }
                            }
                        }
                        None => {
                            // No outline. Only a colour glyph (COLR/CPAL, e.g. emoji) gets the
                            // placeholder box; any other glyph without an outline (notdef, or a
                            // glyph a text font simply has no outline for) draws nothing.
                            if !has_colour_glyph(ctx, font_ref, gid, font_size)
                                || gid == 0
                                || positioned.advance <= 0.0
                            {
                                continue;
                            }
                            let w = positioned.advance as f64;
                            let h = font_size as f64;
                            let gx = positioned.x as f64;
                            let baseline = positioned.y as f64;
                            let rect = Rect::new(gx, baseline - h * 0.8, gx + w, baseline + h * 0.2);
                            push_fill(scene, rect.to_path(0.01), color);
                        }
                    }
                }

                // Decorations: underline and strikethrough rectangles along the run, in layout
                // coordinates like the glyphs.
                let x0 = glyph_run.offset() as f64;
                let x1 = x0 + glyph_run.advance() as f64;
                let baseline = glyph_run.baseline() as f64;
                let metrics = run.font_metrics();
                if let Some(deco) = &style.underline {
                    let size = deco.size.unwrap_or(metrics.underline_size).max(1.0) as f64;
                    let offset = deco.offset.unwrap_or(metrics.underline_offset) as f64;
                    let y = baseline - offset;
                    push_fill(scene, Rect::new(x0, y, x1, y + size).to_path(0.01), deco.brush);
                }
                if let Some(deco) = &style.strikethrough {
                    let size = deco.size.unwrap_or(metrics.strikethrough_size).max(1.0) as f64;
                    let offset = deco.offset.unwrap_or(metrics.strikethrough_offset) as f64;
                    let y = baseline - offset;
                    push_fill(scene, Rect::new(x0, y, x1, y + size).to_path(0.01), deco.brush);
                }
            }
        }
    }
}

fn push_fill(scene: &mut Scene, path: BezPath, color: crate::Rgba8) {
    use piet::RenderContext;
    if color.a == 0 || path.is_empty() {
        return;
    }
    let c = piet::Color::rgba8(color.r, color.g, color.b, color.a);
    scene.fill(path, &c);
}

/// The outline of one glyph scaled to `size` pixels, y flipped so that it grows downward from
/// the baseline, which is at the origin. `None` when the glyph has no outline at all (a colour
/// glyph, or no font); `Some` with an empty path when the glyph has an outline that draws
/// nothing (a space has a zero-command outline box).
fn glyph_path(ctx: &mut ScaleContext, font: Option<FontRef<'_>>, gid: u32, size: f32) -> Option<BezPath> {
    let font = font?;
    let mut scaler = ctx.builder(font).size(size).hint(false).build();
    let outline = scaler.scale_outline(gid as GlyphId)?;
    let mut path = BezPath::new();
    for cmd in outline.path().commands() {
        match cmd {
            ZCommand::MoveTo(p) => path.move_to((p.x as f64, -(p.y as f64))),
            ZCommand::LineTo(p) => path.line_to((p.x as f64, -(p.y as f64))),
            ZCommand::QuadTo(c, p) => {
                path.quad_to((c.x as f64, -(c.y as f64)), (p.x as f64, -(p.y as f64)))
            }
            ZCommand::CurveTo(c1, c2, p) => path.curve_to(
                (c1.x as f64, -(c1.y as f64)),
                (c2.x as f64, -(c2.y as f64)),
                (p.x as f64, -(p.y as f64)),
            ),
            ZCommand::Close => path.close_path(),
        }
    }
    Some(path)
}

/// Whether a glyph is a colour glyph: the font has COLR/CPAL colour outlines and paints this
/// glyph with them.
fn has_colour_glyph(ctx: &mut ScaleContext, font: Option<FontRef<'_>>, gid: u32, size: f32) -> bool {
    let Some(font) = font else {
        return false;
    };
    let mut scaler = ctx.builder(font).size(size).hint(false).build();
    if !scaler.has_color_outlines() {
        return false;
    }
    let mut outline = swash::scale::outline::Outline::new();
    scaler.scale_color_outline_into(gid as GlyphId, &mut outline)
}

/// Strokes a glyph path with a round join and cap, used for synthetic bold.
fn push_stroke(scene: &mut Scene, path: BezPath, color: crate::Rgba8, width: f64) {
    use piet::RenderContext;
    if color.a == 0 || path.is_empty() || width <= 0.0 {
        return;
    }
    let c = piet::Color::rgba8(color.r, color.g, color.b, color.a);
    let style = piet::StrokeStyle::new()
        .line_join(piet::LineJoin::Round)
        .line_cap(piet::LineCap::Round);
    scene.stroke_styled(path, &c, width, &style);
}
