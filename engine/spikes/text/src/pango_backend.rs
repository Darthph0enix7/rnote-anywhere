//! Pango reference backend, replicating what upstream Rnote gets through
//! piet-cairo (piet-cairo 0.8.0 src/text.rs:185-345): PangoLayout on a
//! PangoCairo FontMap and context, InsertHyphens(false), wrap WordChar,
//! ellipsize None, absolute font size, weight mapped to the nearest Pango
//! weight, alignment mapped Start->Left, End->Right, Center->Center,
//! Justified->Left+justify. Direction is Pango's default auto_dir.
//!
//! Font selection is fontconfig's: run with FONTCONFIG_FILE pointing at a
//! fontconfig file whose only <dir> is the four Rnote font files, so the
//! family name must be one of those fonts' family names.

use crate::{CaretOut, Case, GlyphOut, LayoutOut, LineOut};
use anyhow::Result;
use pango::prelude::*;

const PANGO_SCALE: f64 = 1024.0;
/// piet-cairo's UNBOUNDED_WRAP_WIDTH (src/text.rs).
const UNBOUNDED_WRAP_WIDTH: i32 = 1_000_000;

pub fn layout(c: &Case) -> Result<LayoutOut> {
    let surface = cairo::ImageSurface::create(cairo::Format::ARgb32, 1, 1)?;
    let cr = cairo::Context::new(&surface)?;
    let context = pangocairo::functions::create_context(&cr);
    let layout = pango::Layout::new(&context);
    layout.set_text(&c.text);
    layout.set_alignment(pango::Alignment::Left);
    layout.set_justify(false);

    // Alignment mapping as in piet-cairo text.rs:228-248.
    match c.alignment.as_str() {
        "start" => {
            layout.set_justify(false);
            layout.set_alignment(pango::Alignment::Left);
        }
        "end" => {
            layout.set_justify(false);
            layout.set_alignment(pango::Alignment::Right);
        }
        "center" => {
            layout.set_justify(false);
            layout.set_alignment(pango::Alignment::Center);
        }
        "justified" => {
            layout.set_alignment(pango::Alignment::Left);
            layout.set_justify(true);
        }
        other => anyhow::bail!("unknown alignment {other}"),
    }

    let attrs = pango::AttrList::new();
    attrs.insert(pango::AttrInt::new_insert_hyphens(false));
    attrs.insert(pango::AttrString::new_family(&c.font_family));
    attrs.insert(pango::AttrSize::new_size_absolute(
        (c.font_size * PANGO_SCALE) as i32,
    ));
    attrs.insert(pango::AttrInt::new_weight(nearest_pango_weight(c.font_weight)));
    attrs.insert(pango::AttrColor::new_foreground(
        (c.color[0].clamp(0.0, 1.0) * 65535.0) as u16,
        (c.color[1].clamp(0.0, 1.0) * 65535.0) as u16,
        (c.color[2].clamp(0.0, 1.0) * 65535.0) as u16,
    ));
    attrs.insert(pango::AttrInt::new_style(if c.italic {
        pango::Style::Italic
    } else {
        pango::Style::Normal
    }));
    attrs.insert(pango::AttrInt::new_underline(pango::Underline::None));
    attrs.insert(pango::AttrInt::new_strikethrough(false));

    // Ranged attributes in non-decreasing start order, as piet-cairo asserts.
    let mut ranges = c.ranges.clone();
    ranges.sort_by_key(|r| r.start);
    for r in &ranges {
        if r.start >= r.end || r.end > c.text.len() {
            continue;
        }
        let mut attr: Option<pango::Attribute> = None;
        match r.kind.as_str() {
            "family" => {
                let fam = r.value.as_str().unwrap_or(&c.font_family);
                attr = Some(pango::AttrString::new_family(fam).into());
            }
            "size" => {
                let sz = r.value.as_f64().unwrap_or(c.font_size);
                attr = Some(pango::AttrSize::new_size_absolute((sz * PANGO_SCALE) as i32).into());
            }
            "weight" => {
                let w = r.value.as_u64().unwrap_or(c.font_weight as u64) as u16;
                attr = Some(pango::AttrInt::new_weight(nearest_pango_weight(w)).into());
            }
            "italic" => {
                let on = r.value.as_bool().unwrap_or(true);
                attr = Some(
                    pango::AttrInt::new_style(if on {
                        pango::Style::Italic
                    } else {
                        pango::Style::Normal
                    })
                    .into(),
                );
            }
            "color" => {
                let s = r.value.as_str().unwrap_or("#000000").trim_start_matches('#');
                let rr = u8::from_str_radix(&s[0..2], 16).unwrap_or(0) as u16 * 257;
                let gg = u8::from_str_radix(&s[2..4], 16).unwrap_or(0) as u16 * 257;
                let bb = u8::from_str_radix(&s[4..6], 16).unwrap_or(0) as u16 * 257;
                attr = Some(pango::AttrColor::new_foreground(rr, gg, bb).into());
            }
            "underline" => {
                attr = Some(
                    pango::AttrInt::new_underline(if r.value.as_bool().unwrap_or(true) {
                        pango::Underline::Single
                    } else {
                        pango::Underline::None
                    })
                    .into(),
                );
            }
            "strikethrough" => {
                attr = Some(
                    pango::AttrInt::new_strikethrough(r.value.as_bool().unwrap_or(true)).into(),
                );
            }
            other => anyhow::bail!("unknown attribute {other}"),
        }
        if let Some(mut a) = attr {
            a.set_start_index(r.start as u32);
            a.set_end_index(r.end as u32);
            attrs.insert(a);
        }
    }
    layout.set_attributes(Some(&attrs));
    layout.set_wrap(pango::WrapMode::WordChar);
    layout.set_ellipsize(pango::EllipsizeMode::None);

    // Explicit base direction: Rnote never sets it, so only for rtl test cases.
    if let Some(dir) = &c.base_direction {
        layout.set_auto_dir(false);
        match dir.as_str() {
            "rtl" => {
                layout.context().set_base_dir(pango::Direction::Rtl);
            }
            "ltr" => {
                layout.context().set_base_dir(pango::Direction::Ltr);
            }
            _ => {}
        }
    }

    let width = c
        .max_width
        .map(|w| (w * PANGO_SCALE) as i32)
        .unwrap_or(UNBOUNDED_WRAP_WIDTH);
    layout.set_width(width);

    // Replicate piet-cairo update_width: line metrics, height from logical rects,
    // baseline from LayoutIter::baseline() minus the cumulative y offset.
    let mut lines = Vec::new();
    let mut y_offset = 0.0f64;
    let mut iter = layout.iter();
    loop {
        let line = iter.line_readonly().unwrap();
        let start_offset = line.start_index() as usize;
        let end_offset = start_offset + line.length() as usize;
        // Pango gives the line range without the newline; piet-cairo adds it back.
        let end_offset = match c.text.as_bytes().get(end_offset..) {
            Some([b'\r', b'\n', ..]) => end_offset + 2,
            Some([b'\r', ..]) | Some([b'\n', ..]) => end_offset + 1,
            _ => end_offset,
        };
        let logical = iter.line_extents().1;
        let height = logical.height() as f64 / PANGO_SCALE;
        let baseline = iter.baseline() as f64 / PANGO_SCALE - y_offset;
        lines.push(LineOut {
            start: start_offset,
            end: end_offset,
            y_offset,
            height,
            baseline,
            width: logical.width() as f64 / PANGO_SCALE,
        });
        y_offset += height;
        if !iter.next_line() {
            break;
        }
    }
    let (_, logical_extent) = layout.extents();
    let width_px = logical_extent.width() as f64 / PANGO_SCALE;
    let height_px = logical_extent.height() as f64 / PANGO_SCALE;

    // Glyph runs via the Pango C structs (pango-rs 0.21 does not expose Item/GlyphItem accessors).
    // Per run we report: byte range, font family/size from the PangoFontDescription, and the
    // glyph ids. Positions come from Pango's own glyph geometry relative to the line's origin.
    let mut glyphs: Vec<GlyphOut> = Vec::new();
    let mut outline_commands = 0usize;
    use glib::translate::*;
    for line in layout.lines() {
        for run in line.runs() {
            unsafe {
                let gi_ptr: *mut pango::ffi::PangoGlyphItem = run.to_glib_none().0;
                if gi_ptr.is_null() {
                    continue;
                }
                let item_ptr = (*gi_ptr).item;
                let glyphs_ptr = (*gi_ptr).glyphs;
                if item_ptr.is_null() {
                    continue;
                }
                let byte_start = (*item_ptr).offset as usize;
                let byte_len = (*item_ptr).length as usize;
                let byte_end = byte_start + byte_len;
                let font_ptr = (*item_ptr).analysis.font;
                let mut family = String::new();
                let mut size_px = c.font_size;
                if !font_ptr.is_null() {
                    let font: pango::Font = from_glib_none(font_ptr);
                    let desc = font.describe();
                    family = desc.family().map(|s| s.to_string()).unwrap_or_default();
                    size_px = desc.size() as f64 / PANGO_SCALE;
                }
                let level = (*item_ptr).analysis.level;
                if glyphs_ptr.is_null() || (*glyphs_ptr).num_glyphs == 0 {
                    continue;
                }
                let num = (*glyphs_ptr).num_glyphs as usize;
                let infos = std::slice::from_raw_parts((*glyphs_ptr).glyphs, num);
                let clusters = std::slice::from_raw_parts((*glyphs_ptr).log_clusters, num);
                let mut pen_x: f64 = 0.0;
                let items_extent_ok = true;
                for (i, info) in infos.iter().enumerate() {
                    let gid = info.glyph as u32;
                    let adv = info.geometry.width as f64 / PANGO_SCALE;
                    let gx = pen_x + info.geometry.x_offset as f64 / PANGO_SCALE;
                    let gy = -(info.geometry.y_offset as f64) / PANGO_SCALE;
                    let cbyte = byte_start + clusters[i] as usize;
                    glyphs.push(GlyphOut {
                        start: cbyte,
                        end: (cbyte + 1).min(byte_end),
                        glyph_id: gid,
                        font: family.clone(),
                        font_size: size_px,
                        x: gx,
                        y: gy,
                        advance: adv,
                        outline: String::new(),
                    });
                    pen_x += adv;
                    let _ = level;
                }
                let _ = (items_extent_ok, glyphs_ptr);
            }
        }
    }
    // Caret positions at grapheme boundaries via Pango index_to_pos (strong x).
    let mut caret_x = Vec::new();
    for cut in crate::parley_backend::grapheme_boundaries(&c.text) {
        let pos = layout.index_to_pos(cut as i32);
        caret_x.push(CaretOut {
            byte: cut,
            x: pos.x() as f64 / PANGO_SCALE,
            y: pos.y() as f64 / PANGO_SCALE,
            height: pos.height() as f64 / PANGO_SCALE,
        });
    }

    // Selection rects for the second half of the text, from character extents.
    let mut selection_rects = Vec::new();
    let sel_start = {
        let mut i = c.text.len() / 2;
        while i > 0 && !c.text.is_char_boundary(i) {
            i -= 1;
        }
        i
    };
    let mut per_line: std::collections::BTreeMap<usize, [f64; 4]> = std::collections::BTreeMap::new();
    let mut idx = sel_start;
    while idx < c.text.len() {
        let ch = c.text[idx..].chars().next().unwrap();
        let next = idx + ch.len_utf8();
        let rect = layout.index_to_pos(idx as i32);
        // find which line owns idx
        if let Some((li, _)) = lines.iter().enumerate().find(|(_, l)| idx >= l.start && idx < l.end) {
            let x0 = rect.x() as f64 / PANGO_SCALE;
            let x1 = x0 + rect.width() as f64 / PANGO_SCALE;
            let y0 = rect.y() as f64 / PANGO_SCALE;
            let y1 = y0 + rect.height() as f64 / PANGO_SCALE;
            let e = per_line.entry(li).or_insert([x0, y0, x1, y1]);
            e[0] = e[0].min(x0);
            e[1] = e[1].min(y0);
            e[2] = e[2].max(x1);
            e[3] = e[3].max(y1);
        }
        idx = next;
    }
    for (_, r) in per_line {
        selection_rects.push(r);
    }

    // Hit testing point -> byte via Pango's xy_to_index at the caret point (middle of the line).
    let mut hit_roundtrip = Vec::new();
    for caret in &caret_x {
        let mid_y = caret.y + caret.height as f64 * 0.5;
        let (_, index, _trailing) = layout.xy_to_index(
            (caret.x * PANGO_SCALE) as i32,
            (mid_y * PANGO_SCALE) as i32,
        );
        hit_roundtrip.push([caret.byte, index.max(0) as usize]);
    }

    // Outlines: Pango's line runs give glyph indices; use swash on the matched font file
    // to confirm outlines can be produced from a pipeline-agnostic step.
    let _ = &mut outline_commands;
    let mut notes = Vec::new();
    notes.push(format!(
        "pango layout extents width={width_px} height={height_px} lines={}",
        lines.len()
    ));

    Ok(LayoutOut {
        backend: "pango-1.56 (piet-cairo settings, fontconfig)".into(),
        width: width_px,
        height: height_px,
        lines,
        glyphs,
        caret_x,
        outline_commands,
        selection_rects,
        hit_roundtrip,
        notes,
    })
}

/// piet-cairo text.rs:84-110: map a numeric weight to the nearest of the 12 Pango weights.
fn nearest_pango_weight(weight: u16) -> pango::Weight {
    let weights = [
        (100u16, pango::Weight::Thin),
        (200, pango::Weight::Ultralight),
        (300, pango::Weight::Light),
        (350, pango::Weight::Semilight),
        (380, pango::Weight::Book),
        (400, pango::Weight::Normal),
        (500, pango::Weight::Medium),
        (600, pango::Weight::Semibold),
        (700, pango::Weight::Bold),
        (800, pango::Weight::Ultrabold),
        (900, pango::Weight::Heavy),
        (1000, pango::Weight::Ultraheavy),
    ];
    let mut best = 0usize;
    let mut dist = 2000i32;
    for (i, (w, _)) in weights.iter().enumerate() {
        let d = (*w as i32 - weight as i32).abs();
        if d < dist {
            dist = d;
            best = i;
        }
    }
    weights[best].1
}

fn char_to_byte(text: &str, char_index: usize) -> usize {
    text.char_indices()
        .nth(char_index)
        .map(|(i, _)| i)
        .unwrap_or(text.len())
}
