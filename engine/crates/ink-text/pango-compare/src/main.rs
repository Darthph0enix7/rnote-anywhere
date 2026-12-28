//! Pango reference for ink-text: lays the shared test cases out with the same settings that
//! upstream Rnote gets through piet-cairo, and prints JSON.
//!
//! A comparison with the Pango layout of the upstream desktop app:
//! PangoLayout on a PangoCairo font map, `InsertHyphens(false)`, `WrapMode::WordChar`, no
//! ellipsize, absolute font size, weights mapped to the nearest Pango weight, alignment mapped
//! `start -> Left`, `end -> Right`, `center -> Center`, `fill -> Left + justify`. Base direction
//! is Pango's default (auto). Fonts come from fontconfig, restricted by `FONTCONFIG_FILE` to the
//! fonts of `engine/crates/ink-text/fonts` so both sides use identical files.
//!
//! Usage: ink-text-pango-compare <cases.json> <out.json>

use pango::prelude::*;
use serde::{Deserialize, Serialize};

const PANGO_SCALE: f64 = 1024.0;
/// piet-cairo's UNBOUNDED_WRAP_WIDTH (`piet-cairo` 0.8.0 src/text.rs).
const UNBOUNDED_WRAP_WIDTH: i32 = 1_000_000;

#[derive(Debug, Clone, Deserialize)]
struct Case {
    name: String,
    font_family: String,
    font_size: f64,
    font_weight: u16,
    #[serde(default)]
    italic: bool,
    max_width: Option<f64>,
    /// "start" | "center" | "end" | "fill"
    alignment: String,
    text: String,
}

#[derive(Debug, Serialize)]
struct LineOut {
    start: usize,
    end: usize,
    y: f64,
    height: f64,
    baseline: f64,
    width: f64,
}

#[derive(Debug, Serialize)]
struct LayoutOut {
    name: String,
    width: f64,
    height: f64,
    lines: Vec<LineOut>,
}

/// piet-cairo text.rs: map a numeric weight to the nearest of the 12 Pango weights.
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

fn layout_case(c: &Case) -> Result<LayoutOut, Box<dyn std::error::Error>> {
    let surface = cairo::ImageSurface::create(cairo::Format::ARgb32, 1, 1)?;
    let cr = cairo::Context::new(&surface)?;
    let context = pangocairo::functions::create_context(&cr);
    let layout = pango::Layout::new(&context);
    layout.set_font_description(None);
    layout.set_text(&c.text);
    layout.set_alignment(pango::Alignment::Left);
    layout.set_justify(false);
    match c.alignment.as_str() {
        "center" => {
            layout.set_justify(false);
            layout.set_alignment(pango::Alignment::Center);
        }
        "end" => {
            layout.set_justify(false);
            layout.set_alignment(pango::Alignment::Right);
        }
        "fill" => {
            layout.set_alignment(pango::Alignment::Left);
            layout.set_justify(true);
        }
        _ => {
            layout.set_justify(false);
            layout.set_alignment(pango::Alignment::Left);
        }
    }
    let mut attrs = pango::AttrList::new();
    attrs.insert(pango::AttrInt::new_insert_hyphens(false));
    attrs.insert(pango::AttrString::new_family(&c.font_family));
    attrs.insert(pango::AttrSize::new_size_absolute((c.font_size * PANGO_SCALE) as i32));
    attrs.insert(pango::AttrInt::new_weight(nearest_pango_weight(c.font_weight)));
    attrs.insert(pango::AttrInt::new_style(if c.italic {
        pango::Style::Italic
    } else {
        pango::Style::Normal
    }));
    attrs.insert(pango::AttrInt::new_underline(pango::Underline::None));
    attrs.insert(pango::AttrInt::new_strikethrough(false));
    layout.set_attributes(Some(&attrs));
    layout.set_wrap(pango::WrapMode::WordChar);
    layout.set_ellipsize(pango::EllipsizeMode::None);
    let width = c
        .max_width
        .map(|w| (w * PANGO_SCALE) as i32)
        .unwrap_or(UNBOUNDED_WRAP_WIDTH);
    layout.set_width(width);

    // Replicate piet-cairo update_width: line extents from LayoutIter, height from the logical
    // extent, baseline from LayoutIter::baseline() minus the cumulative y offset.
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
            y: y_offset,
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
    Ok(LayoutOut {
        name: c.name.clone(),
        width: logical_extent.width() as f64 / PANGO_SCALE,
        height: logical_extent.height() as f64 / PANGO_SCALE,
        lines,
    })
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let args: Vec<String> = std::env::args().collect();
    if args.len() < 3 {
        eprintln!("usage: ink-text-pango-compare <cases.json> <out.json>");
        std::process::exit(2);
    }
    let cases: Vec<Case> = serde_json::from_str(&std::fs::read_to_string(&args[1])?)?;
    let mut out = Vec::new();
    for c in &cases {
        match layout_case(c) {
            Ok(l) => out.push(l),
            Err(e) => {
                eprintln!("case {}: {e}", c.name);
                return Err(e);
            }
        }
    }
    std::fs::write(&args[2], serde_json::to_string_pretty(&out)?)?;
    Ok(())
}
