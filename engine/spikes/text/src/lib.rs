//! Shared case/output types for the text layout spike.

use serde::{Deserialize, Serialize};

/// One text layout case. Mirrors the fields of upstream `TextStyle` + `TextStroke`
/// (crates/rnote-engine/src/strokes/textstroke.rs:174-222) in simplified form.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Case {
    pub name: String,
    /// Font file (file name inside text/fonts) and the family name as stored in the font.
    pub font_file: String,
    pub font_family: String,
    pub font_size: f64,
    /// Upstream default weight is 500 (textstroke.rs:189).
    #[serde(default = "default_weight")]
    pub font_weight: u16,
    #[serde(default)]
    pub italic: bool,
    #[serde(default)]
    pub color: [f32; 4],
    pub max_width: Option<f64>,
    /// "start" | "center" | "end" | "justified"
    #[serde(default = "default_align")]
    pub alignment: String,
    pub text: String,
    #[serde(default)]
    pub ranges: Vec<RangeAttr>,
    /// Optional base direction: "ltr" | "rtl" | auto. Upstream never sets it (Pango auto).
    #[serde(default)]
    pub base_direction: Option<String>,
}

fn default_weight() -> u16 {
    500
}
fn default_align() -> String {
    "start".to_string()
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RangeAttr {
    pub start: usize,
    pub end: usize,
    pub kind: String,
    /// value: family name, size, weight, colour hex, "true"
    pub value: serde_json::Value,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LineOut {
    pub start: usize,
    pub end: usize,
    pub y_offset: f64,
    pub height: f64,
    /// Baseline distance from the top of the line box.
    pub baseline: f64,
    /// Text advance of the line (excluding trailing whitespace where available).
    pub width: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GlyphOut {
    /// Byte range of the cluster in the original text.
    pub start: usize,
    pub end: usize,
    pub glyph_id: u32,
    pub font: String,
    pub font_size: f64,
    /// Origin of the glyph (baseline, pen advance start), in layout coordinates.
    pub x: f64,
    pub y: f64,
    pub advance: f64,
    /// Outline in layout coordinates (flattened from the font outline), empty if no outline.
    pub outline: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LayoutOut {
    pub backend: String,
    pub width: f64,
    pub height: f64,
    pub lines: Vec<LineOut>,
    /// Glyph records for all lines (x, y are in layout coordinates: y is baseline of the line).
    pub glyphs: Vec<GlyphOut>,
    /// Positions (x of caret) for every grapheme boundary byte offset.
    pub caret_x: Vec<CaretOut>,
    /// Number of glyph outline path commands (absolute), to show outline extraction works.
    pub outline_commands: usize,
    /// Selection rects for range 0..text.len()/2, if a range was requested in the case.
    pub selection_rects: Vec<[f64; 4]>,
    /// Round-trip check: [byte offset, byte offset returned by hit-testing the caret point].
    #[serde(default)]
    pub hit_roundtrip: Vec<[usize; 2]>,
    pub notes: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CaretOut {
    pub byte: usize,
    pub x: f64,
    pub y: f64,
    pub height: f64,
}

/// Flatten a swash outline into an absolute-move SVG-ish path string in layout coordinates.
pub fn swash_outline_to_path(
    font_data: &[u8],
    font_index: u32,
    glyph_id: u16,
    font_size: f32,
    origin_x: f32,
    origin_y: f32,
) -> (String, usize) {
    use swash::scale::ScaleContext;
    use swash::zeno::{Command, PathData};
    use swash::FontRef;

    if font_index != 0 || glyph_id == 0 {
        return (String::new(), 0);
    }
    let Some(font_ref) = FontRef::from_index(font_data, font_index as usize) else {
        return (String::new(), 0);
    };
    let mut ctx = ScaleContext::new();
    let mut scaler = ctx
        .builder(font_ref)
        .size(font_size)
        .hint(false)
        .build();
    let Some(outline) = scaler.scale_outline(glyph_id) else {
        return (String::new(), 0);
    };
    let mut s = String::new();
    let mut cmds = 0usize;
    let mut cur = (0.0f32, 0.0f32);
    // Units are in layout coordinates; y grows downwards (baseline at origin_y).
    let map = |p: swash::zeno::Point| -> (f32, f32) { (origin_x + p.x, origin_y - p.y) };
    for cmd in outline.path().commands() {
        match cmd {
            Command::MoveTo(p) => {
                let (x, y) = map(p);
                s.push_str(&format!("M{:.2},{:.2}", x, y));
                cur = (x, y);
                cmds += 1;
            }
            Command::LineTo(p) => {
                let (x, y) = map(p);
                s.push_str(&format!("L{:.2},{:.2}", x, y));
                cur = (x, y);
                cmds += 1;
            }
            Command::QuadTo(c, p) => {
                let (cx, cy) = map(c);
                let (x, y) = map(p);
                s.push_str(&format!("Q{:.2},{:.2} {:.2},{:.2}", cx, cy, x, y));
                cur = (x, y);
                cmds += 1;
            }
            Command::CurveTo(c1, c2, p) => {
                let (c1x, c1y) = map(c1);
                let (c2x, c2y) = map(c2);
                let (x, y) = map(p);
                s.push_str(&format!(
                    "C{:.2},{:.2} {:.2},{:.2} {:.2},{:.2}",
                    c1x, c1y, c2x, c2y, x, y
                ));
                cur = (x, y);
                cmds += 1;
            }
            Command::Close => {
                s.push('Z');
                cmds += 1;
            }
        }
    }
    let _ = cur;
    (s, cmds)
}

/// Rasterize a list of (font bytes, index, glyph id, size, x, y) into an RGBA image via swash
/// render? Not used: outlines are enough for the measurements.

/// Read a font file from text/fonts/<name>.
pub fn load_font(dir: &std::path::Path, name: &str) -> std::io::Result<Vec<u8>> {
    std::fs::read(dir.join(name))
}

/// Simple PNG writer (RGBA8) using the png crate.
pub fn write_png(path: &std::path::Path, w: u32, h: u32, rgba: &[u8]) -> anyhow::Result<()> {
    let file = std::fs::File::create(path)?;
    let mut enc = png::Encoder::new(std::io::BufWriter::new(file), w, h);
    enc.set_color(png::ColorType::Rgba);
    enc.set_depth(png::BitDepth::Eight);
    let mut writer = enc.write_header()?;
    writer.write_image_data(rgba)?;
    Ok(())
}
pub mod cosmic_backend;
pub mod parley_backend;
pub mod pango_backend;
