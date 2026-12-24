//! cosmic-text backend (cosmic-text 0.19, fontdb 0.23, swash 0.2 outlines).
//! Fonts are supplied only as bytes: the fontdb is created with `Database::new()`
//! (no system fonts) and only the four Rnote font files are loaded.

use crate::{swash_outline_to_path, CaretOut, Case, GlyphOut, LayoutOut, LineOut};
use anyhow::Result;
use cosmic_text::{
    Align, Attrs, Buffer, Cursor, Family, FontSystem, Metrics, Shaping, Style, Weight, Wrap,
};
use std::collections::HashMap;

pub struct CosmicState {
    pub fonts: HashMap<String, Vec<u8>>,
}

fn family_of(name: &str) -> Family<'_> {
    match name {
        "serif" => Family::Serif,
        "sans-serif" | "sans" => Family::SansSerif,
        "monospace" | "mono" => Family::Monospace,
        other => Family::Name(other),
    }
}

/// Byte offsets in the original text of each BufferLine (cosmic splits the text on '\n' / "\r\n").
fn buffer_line_bases(buffer: &Buffer, text: &str) -> Vec<usize> {
    let mut bases = Vec::new();
    let mut base = 0usize;
    for (i, line) in buffer.lines.iter().enumerate() {
        bases.push(base);
        let t = line.text();
        let end = base + t.len();
        let line_end = if text[end..].starts_with("\r\n") {
            end + 2
        } else if text[end..].starts_with('\n') {
            end + 1
        } else {
            end
        };
        let _ = i;
        base = line_end;
    }
    bases
}

pub fn layout(state: &CosmicState, c: &Case) -> Result<LayoutOut> {
    let mut db = fontdb::Database::new();
    for (_, data) in &state.fonts {
        db.load_font_data(data.clone());
    }
    // Generic families map to shipped fonts (the same font Pango would pick for the name
    // if it is a family name; upstream fixture text uses "serif").
    db.set_serif_family("Virgil 3 YOFF");
    db.set_sans_serif_family("OpenDyslexic");
    db.set_monospace_family("TT2020Base");

    let mut font_system = FontSystem::new_with_locale_and_db("en-US".to_string(), db);

    let size = c.font_size as f32;
    // cosmic-text line height is Metrics.line_height = font_size * line_height_scale.
    // scale 1.0 gives line_height == font_size (Pango uses the font's natural height).
    let metrics = Metrics::relative(size, 1.0);

    let mut buffer = Buffer::new_empty(metrics);
    let default_attrs = Attrs::new()
        .family(family_of(&c.font_family))
        .weight(Weight(c.font_weight))
        .style(if c.italic { Style::Italic } else { Style::Normal })
        .color(cosmic_text::Color::rgba(
            (c.color[0] * 255.0) as u8,
            (c.color[1] * 255.0) as u8,
            (c.color[2] * 255.0) as u8,
            (c.color[3] * 255.0) as u8,
        ))
        .metrics(metrics);

    // Spans by UTF-8 byte range.
    let mut cuts: Vec<usize> = vec![0, c.text.len()];
    for r in &c.ranges {
        cuts.push(r.start.min(c.text.len()));
        cuts.push(r.end.min(c.text.len()));
    }
    cuts.sort();
    cuts.dedup();
    cuts.retain(|&x| c.text.is_char_boundary(x));

    let mut spans: Vec<(&str, Attrs)> = Vec::new();
    for w in cuts.windows(2) {
        let (s, e) = (w[0], w[1]);
        if s >= e {
            continue;
        }
        let mut a = default_attrs.clone();
        for r in &c.ranges {
            if r.start <= s && e <= r.end {
                match r.kind.as_str() {
                    "family" => {
                        let fam = r.value.as_str().unwrap_or(&c.font_family);
                        a = a.family(family_of(fam));
                    }
                    "size" => {
                        let sz = r.value.as_f64().unwrap_or(c.font_size) as f32;
                        a = a.metrics(Metrics::relative(sz, 1.0));
                    }
                    "weight" => {
                        let wgt = r.value.as_u64().unwrap_or(c.font_weight as u64);
                        a = a.weight(Weight(wgt as u16));
                    }
                    "italic" => {
                        let on = r.value.as_bool().unwrap_or(true);
                        a = a.style(if on { Style::Italic } else { Style::Normal });
                    }
                    "color" => {
                        let s = r.value.as_str().unwrap_or("#000000").trim_start_matches('#');
                        let r0 = u8::from_str_radix(&s[0..2], 16).unwrap_or(0);
                        let g0 = u8::from_str_radix(&s[2..4], 16).unwrap_or(0);
                        let b0 = u8::from_str_radix(&s[4..6], 16).unwrap_or(0);
                        let a0 = if s.len() >= 8 {
                            u8::from_str_radix(&s[6..8], 16).unwrap_or(255)
                        } else {
                            255
                        };
                        a = a.color(cosmic_text::Color::rgba(r0, g0, b0, a0));
                    }
                    "underline" => {
                        a = a.underline(if r.value.as_bool().unwrap_or(true) {
                            cosmic_text::UnderlineStyle::Single
                        } else {
                            cosmic_text::UnderlineStyle::None
                        });
                    }
                    "strikethrough" => {
                        if r.value.as_bool().unwrap_or(true) {
                            a = a.strikethrough();
                        }
                    }
                    other => anyhow::bail!("unknown attribute {other}"),
                }
            }
        }
        spans.push((&c.text[s..e], a));
    }
    let align = match c.alignment.as_str() {
        "start" => Some(Align::Left),
        "center" => Some(Align::Center),
        "end" => Some(Align::Right),
        "justified" => Some(Align::Justified),
        other => anyhow::bail!("unknown alignment {other}"),
    };
    buffer.set_rich_text(spans, &default_attrs, Shaping::Advanced, align);
    buffer.set_wrap(Wrap::WordOrGlyph);
    buffer.set_size(c.max_width.map(|w| w as f32), None);
    buffer.shape_until_scroll(&mut font_system, false);

    let bases = buffer_line_bases(&buffer, &c.text);

    let mut lines = Vec::new();
    let mut glyphs = Vec::new();
    let mut outline_commands = 0usize;
    let mut notes = Vec::new();

    let face_name = |db: &fontdb::Database, id: fontdb::ID| -> String {
        db.face(id)
            .map(|f| f.families.first().map(|(n, _)| n.clone()).unwrap_or_default())
            .unwrap_or_default()
    };
    let mut runs_seen = 0usize;
    for run in buffer.layout_runs() {
        let base = *bases.get(run.line_i).unwrap_or(&0);
        let line_text = run.text;
        // Visual line range from its glyphs (glyph start/end are byte offsets into run.text).
        let (lstart, lend) = match (
            run.glyphs.iter().map(|g| g.start).min(),
            run.glyphs.iter().map(|g| g.end).max(),
        ) {
            (Some(s), Some(e)) if e > s => ((base + s).min(c.text.len()), (base + e).min(c.text.len())),
            _ => {
                // Empty visual line (blank paragraph): span up to and including its newline.
                let end = ((base + line_text.len())
                    + if c.text[(base + line_text.len()).min(c.text.len())..].starts_with('\n') {
                        1
                    } else {
                        0
                    })
                .min(c.text.len());
                (base.min(c.text.len()), end)
            }
        };
        for g in run.glyphs.iter() {
            let gx = g.x + g.x_offset;
            let gy = run.line_y + g.y_offset;
            let (data, index) = font_system
                .db()
                .face_source(g.font_id)
                .map(|(src, idx)| {
                    let bytes = match src {
                        fontdb::Source::Binary(b) => b.as_ref().as_ref().to_vec(),
                        _ => Vec::new(),
                    };
                    (bytes, idx)
                })
                .unwrap_or((Vec::new(), 0));
            let (outline, cmds) =
                swash_outline_to_path(&data, index, g.glyph_id, g.font_size, gx, gy);
            outline_commands += cmds;
            glyphs.push(GlyphOut {
                start: (base + g.start).min(c.text.len()),
                end: (base + g.end).min(c.text.len()),
                glyph_id: g.glyph_id as u32,
                font: face_name(font_system.db(), g.font_id),
                font_size: g.font_size as f64,
                x: gx as f64,
                y: gy as f64,
                advance: g.w as f64,
                outline,
            });
        }
        lines.push(LineOut {
            start: lstart,
            end: lend,
            y_offset: run.line_top as f64,
            height: run.line_height as f64,
            baseline: run.line_y as f64,
            width: run.line_w as f64,
        });
        runs_seen += 1;
    }
    notes.push(format!(
        "cosmic buffer.lines={} runs={} metrics.line_height={} line_w_max={}",
        buffer.lines.len(),
        runs_seen,
        metrics.line_height,
        lines.iter().map(|l| l.width).fold(0.0f64, f64::max)
    ));

    // Caret positions at every grapheme boundary via Cursor + cursor_position (byte -> point).
    let mut caret_x = Vec::new();
    for cut in crate::parley_backend::grapheme_boundaries(&c.text) {
        // Find line_i whose [start, end) covers cut (or the last line for the end).
        let li = lines
            .iter()
            .position(|l| cut >= l.start && cut < l.end)
            .or_else(|| lines.len().checked_sub(1));
        if let Some(li) = li {
            let line_start = lines[li].start;
            let line_end_text = {
                let b = bases.get(li).copied().unwrap_or(0);
                b
            };
            let _ = line_end_text;
            // The cursor index is a byte index within buffer.lines[li].text().
            let idx = cut.saturating_sub(line_start).min(c.text.len() - line_start);
            let idx = floor_char_boundary(&c.text[line_start..], idx);
            let cur = Cursor::new(li, idx);
            if let Some((x, y)) = buffer.cursor_position(&cur) {
                caret_x.push(CaretOut {
                    byte: cut,
                    x: x as f64,
                    y: y as f64,
                    height: lines[li].height,
                });
            }
        }
    }

    // Selection rectangles for the second half of the text, from glyph boxes per line.
    let mut selection_rects = Vec::new();
    let sel_start = floor_char_boundary(&c.text, c.text.len() / 2);
    let mut per_line: HashMap<usize, [f32; 4]> = HashMap::new();
    for run in buffer.layout_runs() {
        let base = *bases.get(run.line_i).unwrap_or(&0);
        for g in run.glyphs.iter() {
            let gs = base + g.start;
            let ge = base + g.end;
            if ge > sel_start && gs < c.text.len() {
                let e = per_line.entry(run.line_i).or_insert([
                    f32::MAX,
                    run.line_top,
                    f32::MIN,
                    run.line_top + run.line_height,
                ]);
                e[0] = e[0].min(g.x);
                e[1] = e[1].min(run.line_top);
                e[2] = e[2].max(g.x + g.w);
                e[3] = e[3].max(run.line_top + run.line_height);
            }
        }
    }
    let mut keys: Vec<usize> = per_line.keys().copied().collect();
    keys.sort();
    for k in keys {
        let e = per_line[&k];
        selection_rects.push([e[0] as f64, e[1] as f64, e[2] as f64, e[3] as f64]);
    }

    // Hit testing point -> byte: caret point moved to the middle of its line, then Buffer::hit.
    let mut hit_roundtrip = Vec::new();
    for caret in &caret_x {
        let mid_y = caret.y + caret.height as f64 * 0.5;
        if let Some(cur) = buffer.hit(caret.x as f32, mid_y as f32) {
            let base = *bases.get(cur.line).unwrap_or(&0);
            hit_roundtrip.push([caret.byte, base + cur.index]);
        }
    }

    let width = lines.iter().map(|l| l.width).fold(0.0f64, f64::max);
    let height = lines.iter().map(|l| l.y_offset + l.height).fold(0.0f64, f64::max);
    let _ = font_system.into_locale_and_db();
    Ok(LayoutOut {
        backend: "cosmic-text-0.19.0".into(),
        width,
        height,
        lines,
        glyphs,
        caret_x,
        outline_commands,
        selection_rects,
        hit_roundtrip,
        notes,
    })
}

fn floor_char_boundary(s: &str, mut i: usize) -> usize {
    i = i.min(s.len());
    while i > 0 && !s.is_char_boundary(i) {
        i -= 1;
    }
    i
}
