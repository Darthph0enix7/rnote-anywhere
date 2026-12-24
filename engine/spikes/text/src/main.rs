//! text-spike: run text layout cases through parley, cosmic-text and Pango (the
//! reference), write JSON results and contact sheets.
//!
//! Usage (inside the engine image, cwd /repo/engine/spikes/text):
//!   text-spike <cases.json> <out.json> [<out_dir>]

use anyhow::Result;
use spike_text::{cosmic_backend, pango_backend, parley_backend, Case, LayoutOut};
use std::path::Path;

fn main() -> Result<()> {
    let args: Vec<String> = std::env::args().collect();
    if args.len() < 3 {
        eprintln!("usage: text-spike <cases.json> <out.json> [out_dir]");
        std::process::exit(2);
    }
    let cases_path = &args[1];
    let out_path = &args[2];
    let out_dir = args.get(3).map(|s| s.to_string());

    let cases: Vec<Case> = serde_json::from_str(&std::fs::read_to_string(cases_path)?)?;
    let font_dir = Path::new("fonts");
    let mut fonts = std::collections::HashMap::new();
    for f in std::fs::read_dir(font_dir)? {
        let f = f?;
        let name = f.file_name().to_string_lossy().to_string();
        if name.ends_with(".ttf") {
            fonts.insert(name, std::fs::read(f.path())?);
        }
    }
    let parley_state = parley_backend::ParleyState { fonts: fonts.clone() };
    let cosmic_state = cosmic_backend::CosmicState { fonts: fonts.clone() };

    let mut results = Vec::new();
    for c in &cases {
        let parley = parley_backend::layout(&parley_state, c, font_dir);
        let cosmic = cosmic_backend::layout(&cosmic_state, c);
        let pango = pango_backend::layout(c);
        results.push(serde_json::json!({
            "case": c.name,
            "parley": parley.as_ref().ok(),
            "parley_error": parley.as_ref().err().map(|e| e.to_string()),
            "cosmic": cosmic.as_ref().ok(),
            "cosmic_error": cosmic.as_ref().err().map(|e| e.to_string()),
            "pango": pango.as_ref().ok(),
            "pango_error": pango.as_ref().err().map(|e| e.to_string()),
        }));
        eprintln!(
            "case {}: parley={} cosmic={} pango={}",
            c.name,
            parley.is_ok(),
            cosmic.is_ok(),
            pango.is_ok()
        );
        std::fs::write(out_path, serde_json::to_string_pretty(&results)?)?;
        if let Some(dir) = &out_dir {
            for (name, r) in [("parley", &parley), ("cosmic", &cosmic), ("pango", &pango)] {
                if let Ok(l) = r {
                    render_contact_sheet(&paths::join(dir, &format!("{}_{}.png", c.name, name)), l);
                }
            }
        }
    }
    std::fs::write(out_path, serde_json::to_string_pretty(&results)?)?;
    Ok(())
}

mod paths {
    pub fn join(a: &str, b: &str) -> std::path::PathBuf {
        std::path::Path::new(a).join(b)
    }
}

/// Draw filled glyph outlines onto a white canvas to eyeball layout and outlines.
fn render_contact_sheet(path: &Path, l: &LayoutOut) {
    let pad = 8.0f64;
    let w = (l.width + 2.0 * pad).ceil().max(8.0) as u32;
    let h = (l.height + 2.0 * pad).ceil().max(8.0) as u32;
    let scale = 1u32;
    let (w, h) = (w * scale, h * scale);
    if w > 8000 || h > 8000 {
        return;
    }
    let mut rgba = vec![255u8; (w * h * 4) as usize];
    // Fill scanline polygons from the path strings (M/L/Q/C/Z) using nonzero winding.
    for g in &l.glyphs {
        if g.outline.is_empty() {
            continue;
        }
        let polys = parse_path(&g.outline);
        fill_polys(&mut rgba, w, h, &polys, pad, pad, [0, 0, 0, 255]);
    }
    let _ = spike_text::write_png(path, w, h, &rgba);
}

/// Parse an absolute SVG-ish path (M/L/Q/C/Z, comma and space separated) into polylines.
/// Curves are flattened linearly at 8 segments.
fn parse_path(s: &str) -> Vec<Vec<(f32, f32)>> {
    let mut polys: Vec<Vec<(f32, f32)>> = Vec::new();
    let mut cur: Vec<(f32, f32)> = Vec::new();
    let bytes = s.as_bytes();
    let mut i = 0usize;
    let mut cmd = b'M';
    let mut nums: Vec<f32> = Vec::new();
    let flush = |cmd: u8, nums: &mut Vec<f32>, cur: &mut Vec<(f32, f32)>, polys: &mut Vec<Vec<(f32, f32)>>| {
        let n = nums.len();
        match cmd {
            b'M' => {
                if n < 2 {
                    return;
                }
                if !cur.is_empty() {
                    polys.push(std::mem::take(cur));
                }
                let p = (nums[0], nums[1]);
                cur.push(p);
                // Extra pairs after M are implicit L.
                for k in (2..n).step_by(2) {
                    cur.push((nums[k], nums[k + 1]));
                }
            }
            b'L' => {
                for k in (0..n).step_by(2) {
                    cur.push((nums[k], nums[k + 1]));
                }
            }
            b'Q' => {
                let start = *cur.last().unwrap_or(&(0.0, 0.0));
                for k in (0..n).step_by(4) {
                    let (c, p) = ((nums[k], nums[k + 1]), (nums[k + 2], nums[k + 3]));
                    for t in 1..=8 {
                        let t = t as f32 / 8.0;
                        let mt = 1.0 - t;
                        let x = mt * mt * start.0 + 2.0 * mt * t * c.0 + t * t * p.0;
                        let y = mt * mt * start.1 + 2.0 * mt * t * c.1 + t * t * p.1;
                        cur.push((x, y));
                    }
                }
            }
            b'C' => {
                let start = *cur.last().unwrap_or(&(0.0, 0.0));
                for k in (0..n).step_by(6) {
                    let (c1, c2, p) = (
                        (nums[k], nums[k + 1]),
                        (nums[k + 2], nums[k + 3]),
                        (nums[k + 4], nums[k + 5]),
                    );
                    for t in 1..=8 {
                        let t = t as f32 / 8.0;
                        let mt = 1.0 - t;
                        let x = mt * mt * mt * start.0
                            + 3.0 * mt * mt * t * c1.0
                            + 3.0 * mt * t * t * c2.0
                            + t * t * t * p.0;
                        let y = mt * mt * mt * start.1
                            + 3.0 * mt * mt * t * c1.1
                            + 3.0 * mt * t * t * c2.1
                            + t * t * t * p.1;
                        cur.push((x, y));
                    }
                }
            }
            b'Z' => {
                if !cur.is_empty() {
                    polys.push(std::mem::take(cur));
                }
            }
            _ => {}
        }
        nums.clear();
    };
    while i < bytes.len() {
        let b = bytes[i];
        if b.is_ascii_alphabetic() {
            flush(cmd, &mut nums, &mut cur, &mut polys);
            cmd = b;
            i += 1;
        } else if b.is_ascii_digit() || b == b'-' || b == b'.' {
            let st = i;
            while i < bytes.len() && (bytes[i].is_ascii_digit() || bytes[i] == b'-' || bytes[i] == b'.') {
                i += 1;
            }
            if let Ok(v) = s[st..i].parse::<f32>() {
                nums.push(v);
            }
        } else {
            i += 1;
        }
    }
    flush(cmd, &mut nums, &mut cur, &mut polys);
    if !cur.is_empty() {
        polys.push(cur);
    }
    polys
}

/// Nonzero-winding scanline fill, alpha blended black over the buffer.
fn fill_polys(rgba: &mut [u8], w: u32, h: u32, polys: &[Vec<(f32, f32)>], ox: f64, oy: f64, color: [u8; 4]) {
    let mut edges: Vec<(f32, f32, f32, f32)> = Vec::new();
    for p in polys {
        for k in 0..p.len() {
            let a = p[k];
            let b = p[(k + 1) % p.len()];
            let a = (a.0 + ox as f32, a.1 + oy as f32);
            let b = (b.0 + ox as f32, b.1 + oy as f32);
            if a.1 != b.1 {
                edges.push((a.0, a.1, b.0, b.1));
            }
        }
    }
    if edges.is_empty() {
        return;
    }
    let mut xs: Vec<(f32, i32)> = Vec::new();
    for y in 0..h {
        let yc = y as f32 + 0.5;
        xs.clear();
        for &(x0, y0, x1, y1) in &edges {
            let (lo, hi) = if y0 < y1 { (y0, y1) } else { (y1, y0) };
            if yc >= lo && yc < hi {
                let t = (yc - y0) / (y1 - y0);
                let x = x0 + t * (x1 - x0);
                let dir = if y0 < y1 { 1 } else { -1 };
                xs.push((x, dir));
            }
        }
        xs.sort_by(|a, b| a.0.partial_cmp(&b.0).unwrap_or(std::cmp::Ordering::Equal));
        let mut wind = 0;
        for k in 0..xs.len().saturating_sub(1) {
            wind += xs[k].1;
            if wind != 0 {
                let xa = xs[k].0.ceil().max(0.0) as u32;
                let xb = xs[k + 1].0.ceil().min(w as f32).max(0.0) as u32;
                for x in xa..xb.min(w) {
                    let idx = ((y * w + x) * 4) as usize;
                    if idx + 3 < rgba.len() {
                        rgba[idx] = color[0];
                        rgba[idx + 1] = color[1];
                        rgba[idx + 2] = color[2];
                        rgba[idx + 3] = color[3];
                    }
                }
            }
        }
    }
}
