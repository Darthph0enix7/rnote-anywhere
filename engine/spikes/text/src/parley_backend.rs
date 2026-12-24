//! Parley backend (parley 0.13 + fontique 0.13 + swash 0.2 outlines).
//! Fonts are supplied only as bytes: the fontique collection is created with
//! system_fonts: false and only the four Rnote font files are registered.

use crate::{swash_outline_to_path, CaretOut, Case, GlyphOut, LayoutOut, LineOut};
use anyhow::Result;
use parley::style::{FontFamily, FontStyle, FontWeight, StyleProperty};
use parley::{Alignment, AlignmentOptions, FontContext, LayoutContext};
use std::collections::HashMap;

pub struct ParleyState {
    pub fonts: HashMap<String, Vec<u8>>,
}

fn font_size_px(c: &Case) -> f32 {
    c.font_size as f32
}

/// Build a parley layout for one case. `scale` is 1.0 (layout units == px).
pub fn layout(
    state: &ParleyState,
    c: &Case,
    _font_dir: &std::path::Path,
) -> Result<LayoutOut> {
    let mut font_cx = FontContext {
        collection: parley::fontique::Collection::new(parley::fontique::CollectionOptions {
            shared: false,
            system_fonts: false,
        }),
        source_cache: Default::default(),
    };
    // Register the four fonts as bytes.
    for (name, data) in &state.fonts {
        let blob = parley::fontique::Blob::<u8>::from(data.clone());
        font_cx.collection.register_fonts(blob, None);
        let _ = name;
    }
    let mut layout_cx: LayoutContext<[u8; 4]> = LayoutContext::new();

    let default_weight = FontWeight::new(c.font_weight as f32);
    let default_style = if c.italic {
        FontStyle::Italic
    } else {
        FontStyle::Normal
    };
    let family: FontFamily<'_> = FontFamily::Source(c.font_family.as_str().into());
    let size = font_size_px(c);

    let mut builder = layout_cx.ranged_builder(&mut font_cx, &c.text, 1.0, false);
    builder.push_default(StyleProperty::FontFamily(family.clone()));
    builder.push_default(StyleProperty::FontSize(size));
    builder.push_default(StyleProperty::FontWeight(default_weight));
    builder.push_default(StyleProperty::FontStyle(default_style));
    let default_color: [u8; 4] = [
        (c.color[0].clamp(0.0, 1.0) * 255.0).round() as u8,
        (c.color[1].clamp(0.0, 1.0) * 255.0).round() as u8,
        (c.color[2].clamp(0.0, 1.0) * 255.0).round() as u8,
        (c.color[3].clamp(0.0, 1.0) * 255.0).round() as u8,
    ];
    builder.push_default(StyleProperty::Brush(default_color));

    for r in &c.ranges {
        let start = r.start.min(c.text.len());
        let end = r.end.min(c.text.len());
        if start >= end {
            continue;
        }
        let range = start..end;
        match r.kind.as_str() {
            "family" => {
                let fam = r.value.as_str().unwrap_or(&c.font_family);
                builder.push(
                    StyleProperty::FontFamily(FontFamily::Source(fam.to_string().into())),
                    range,
                );
            }
            "size" => {
                let sz = r.value.as_f64().unwrap_or(c.font_size) as f32;
                builder.push(StyleProperty::FontSize(sz), range);
            }
            "weight" => {
                let w = r.value.as_u64().unwrap_or(c.font_weight as u64) as f32;
                builder.push(StyleProperty::FontWeight(FontWeight::new(w)), range);
            }
            "italic" => {
                let on = r.value.as_bool().unwrap_or(true);
                builder.push(
                    StyleProperty::FontStyle(if on {
                        FontStyle::Italic
                    } else {
                        FontStyle::Normal
                    }),
                    range,
                );
            }
            "color" => {
                let col = parse_color(&r.value)?;
                builder.push(StyleProperty::Brush(col), range);
            }
            "underline" => {
                builder.push(StyleProperty::Underline(r.value.as_bool().unwrap_or(true)), range);
            }
            "strikethrough" => {
                builder.push(
                    StyleProperty::Strikethrough(r.value.as_bool().unwrap_or(true)),
                    range,
                );
            }
            other => anyhow::bail!("unknown attribute {other}"),
        }
    }
    let mut parley_layout = builder.build(&c.text);
    let align = match c.alignment.as_str() {
        "start" => Alignment::Start,
        "center" => Alignment::Center,
        "end" => Alignment::End,
        "justified" => Alignment::Justify,
        other => anyhow::bail!("unknown alignment {other}"),
    };
    let max_advance = c.max_width.map(|w| w as f32);
    parley_layout.break_all_lines(max_advance);
    // Note: parley applies alignment at break time? set_alignment then break again.
    parley_layout.set_alignment(align, AlignmentOptions::default());
    parley_layout.break_all_lines(max_advance);

    let mut lines = Vec::new();
    let mut glyphs = Vec::new();
    let mut outline_commands = 0usize;
    let mut notes = Vec::new();

    for (li, line) in parley_layout.lines().enumerate() {
        let m = *line.metrics();
        let tr = line.text_range();
        lines.push(LineOut {
            start: tr.start,
            end: tr.end,
            y_offset: m.block_min_coord as f64,
            height: m.line_height as f64,
            baseline: m.baseline as f64,
            width: m.advance as f64,
        });
        let _ = li;
        for item in line.items() {
            if let parley::layout::PositionedLayoutItem::GlyphRun(run) = item {
                let run_data = run.run();
                let font_data = run_data.font();
                let font_name = font_name_of(&state.fonts, &font_data.data.as_ref());
                let base_x = run.offset();
                let base_y = run.baseline();
                for glyph in run.positioned_glyphs() {
                    // Positioned glyph x/y are relative to the line; add baseline/offset.
                    let gx = base_x + glyph.x;
                    let gy = base_y + glyph.y;
                    let (outline, cmds) = swash_outline_to_path(
                        font_data.data.as_ref(),
                        font_data.index,
                        glyph.id as u16,
                        run_data.font_size(),
                        gx,
                        gy,
                    );
                    outline_commands += cmds;
                    glyphs.push(GlyphOut {
                        start: usize::MAX, // parley positions don't carry byte ranges per glyph
                        end: 0,
                        glyph_id: glyph.id,
                        font: font_name.clone(),
                        font_size: run_data.font_size() as f64,
                        x: gx as f64,
                        y: gy as f64,
                        advance: glyph.advance as f64,
                        outline,
                    });
                }
            }
        }
    }

    // Caret positions at every grapheme boundary.
    let mut caret_x = Vec::new();
    for cut in grapheme_boundaries(&c.text) {
        if let Some((line, x)) = parley_layout.primary_caret(cut) {
            let m = line.metrics();
            caret_x.push(CaretOut {
                byte: cut,
                x: x as f64,
                y: m.block_min_coord as f64,
                height: m.line_height as f64,
            });
        }
    }

    // Selection rectangles for the second half of the text via parley's editing::Selection.
    let mut selection_rects = Vec::new();
    {
        let sel_start = c.text.len() / 2;
        let mut i = sel_start;
        while i > 0 && !c.text.is_char_boundary(i) {
            i -= 1;
        }
        let anchor = parley::editing::Cursor::from_byte_index(&parley_layout, i, parley::Affinity::Downstream);
        let focus = parley::editing::Cursor::from_byte_index(&parley_layout, c.text.len(), parley::Affinity::Downstream);
        let sel = parley::editing::Selection::new(anchor, focus);
        for (bb, _line_idx) in sel.geometry(&parley_layout) {
            selection_rects.push([bb.x0, bb.y0, bb.x1, bb.y1]);
        }
    }

    // Hit testing point -> byte: take each caret point (moved into the middle of the line) and
    // ask parley which byte the point resolves to.
    let mut hit_roundtrip = Vec::new();
    for caret in &caret_x {
        let mid_y = caret.y + caret.height as f64 * 0.5;
        let cur = parley::editing::Cursor::from_point(&parley_layout, caret.x as f32, mid_y as f32);
        hit_roundtrip.push([caret.byte, cur.index()]);
    }

    notes.push(format!(
        "layout_width={} layout_height={} full_width={}",
        parley_layout.width(),
        parley_layout.height(),
        parley_layout.full_width()
    ));

    Ok(LayoutOut {
        backend: "parley-0.13.0".into(),
        width: parley_layout.width() as f64,
        height: parley_layout.height() as f64,
        lines,
        glyphs,
        caret_x,
        outline_commands,
        selection_rects,
        hit_roundtrip,
        notes,
    })
}

fn parse_color(v: &serde_json::Value) -> Result<[u8; 4]> {
    if let Some(s) = v.as_str() {
        let s = s.trim_start_matches('#');
        let (r, g, b, a) = match s.len() {
            6 => (u8::from_str_radix(&s[0..2], 16)?, u8::from_str_radix(&s[2..4], 16)?, u8::from_str_radix(&s[4..6], 16)?, 255),
            8 => (u8::from_str_radix(&s[0..2], 16)?, u8::from_str_radix(&s[2..4], 16)?, u8::from_str_radix(&s[4..6], 16)?, u8::from_str_radix(&s[6..8], 16)?),
            _ => anyhow::bail!("bad colour {s}"),
        };
        return Ok([r, g, b, a]);
    }
    if let Some(a) = v.as_array() {
        if a.len() == 4 {
            return Ok([a[0].as_u64().unwrap_or(0) as u8, a[1].as_u64().unwrap_or(0) as u8, a[2].as_u64().unwrap_or(0) as u8, a[3].as_u64().unwrap_or(255) as u8]);
        }
    }
    anyhow::bail!("bad colour value {v}")
}

fn font_name_of(fonts: &HashMap<String, Vec<u8>>, data: &[u8]) -> String {
    for (name, d) in fonts {
        if d.as_slice() == data {
            return name.clone();
        }
    }
    "?".to_string()
}

pub fn grapheme_boundaries(text: &str) -> Vec<usize> {
    use unicode_segmentation::UnicodeSegmentation;
    let mut out: Vec<usize> = text.grapheme_indices(true).map(|(i, _)| i).collect();
    out.push(text.len());
    out
}
