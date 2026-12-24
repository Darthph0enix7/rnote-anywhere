//! svg-spike: parse SVG with usvg 0.47 and rasterise with resvg 0.47 (the matching
//! pair), measure time and peak memory at 1x/2x/4x, test a sub-area render, and
//! write PNGs for comparison with rnote-cli's export.
//!
//! Usage inside the engine image (cwd /repo/engine/spikes/svg):
//!   svg-spike <input.svg> <out_prefix> [fonts_dir]
//!
//! Also supports: svg-spike --pdf-page <pdf> <page_index> <out.svg> to run the
//! pinned hayro-svg conversion (feature "hayro").

use anyhow::Result;
use resvg::{tiny_skia, usvg};
use std::time::Instant;

fn peak_rss_kb() -> u64 {
    // Linux: VmHWM in /proc/self/status is the peak resident set size in kB.
    if let Ok(s) = std::fs::read_to_string("/proc/self/status") {
        for line in s.lines() {
            if let Some(rest) = line.strip_prefix("VmHWM:") {
                return rest.trim().split_whitespace().next().and_then(|v| v.parse().ok()).unwrap_or(0);
            }
        }
    }
    0
}

fn current_rss_kb() -> u64 {
    if let Ok(s) = std::fs::read_to_string("/proc/self/status") {
        for line in s.lines() {
            if let Some(rest) = line.strip_prefix("VmRSS:") {
                return rest.trim().split_whitespace().next().and_then(|v| v.parse().ok()).unwrap_or(0);
            }
        }
    }
    0
}

fn main() -> Result<()> {
    let args: Vec<String> = std::env::args().collect();
    if args.len() >= 4 && args[1] == "--pdf-page" {
        let pdf_path = &args[2];
        let page_i: usize = args[3].parse()?;
        let out_svg = args.get(4).cloned().unwrap_or_else(|| "page.svg".to_string());
        return pdf_to_svg(pdf_path, page_i, &out_svg);
    }
    if args.len() < 3 {
        eprintln!("usage: svg-spike <input.svg> <out_prefix> [fonts_dir] | svg-spike --pdf-page <pdf> <page> [out.svg]");
        std::process::exit(2);
    }
    let input = &args[1];
    let prefix = &args[2];
    let fonts_dir = args.get(3).cloned().unwrap_or_else(|| "/repo/engine/spikes/text/fonts".to_string());

    let data = std::fs::read(input)?;
    let mut options = usvg::Options::default();
    // Fonts: only the supplied files, no system fonts (system_fonts is on by default in
    // resvg/usvg builds with the feature; clear the db and add ours).
    let mut db = usvg::fontdb::Database::new();
    if let Ok(rd) = std::fs::read_dir(&fonts_dir) {
        for f in rd.flatten() {
            if f.path().extension().map(|e| e == "ttf" || e == "otf").unwrap_or(false) {
                db.load_font_data(std::fs::read(f.path())?);
            }
        }
    }
    db.set_serif_family("Virgil 3 YOFF");
    db.set_sans_serif_family("OpenDyslexic");
    let n_fonts = db.faces().count();
    *options.fontdb_mut() = db;

    let t_parse = Instant::now();
    let tree = usvg::Tree::from_data(&data, &options)?;
    let parse_ms = t_parse.elapsed().as_secs_f64() * 1000.0;
    let size = tree.size();
    let rss_after_parse = current_rss_kb();
    println!(
        "INPUT {} bytes={} size={:.1}x{:.1} parse_ms={:.2} rss_after_parse={}kB peak={}kB fonts={}",
        input,
        data.len(),
        size.width(),
        size.height(),
        parse_ms,
        rss_after_parse,
        peak_rss_kb(),
        n_fonts
    );

    for (label, scale) in [("1x", 1.0f32), ("2x", 2.0f32), ("4x", 4.0f32)] {
        let w = (size.width() * scale).ceil() as u32;
        let h = (size.height() * scale).ceil() as u32;
        let t0 = Instant::now();
        let mut pixmap = tiny_skia::Pixmap::new(w, h).ok_or_else(|| anyhow::anyhow!("pixmap alloc failed {w}x{h}"))?;
        let alloc_ms = t0.elapsed().as_secs_f64() * 1000.0;
        let t1 = Instant::now();
        resvg::render(&tree, tiny_skia::Transform::from_scale(scale, scale), &mut pixmap.as_mut());
        let render_ms = t1.elapsed().as_secs_f64() * 1000.0;
        let t2 = Instant::now();
        let png = pixmap.encode_png()?;
        let encode_ms = t2.elapsed().as_secs_f64() * 1000.0;
        let out = format!("{prefix}_{label}.png");
        std::fs::write(&out, &png)?;
        println!(
            "  {label} {}x{} alloc_ms={alloc_ms:.2} render_ms={render_ms:.2} encode_png_ms={encode_ms:.2} png_bytes={} peak_rss={}kB rss_now={}kB -> {out}",
            w, h, png.len(), peak_rss_kb(), current_rss_kb()
        );
    }

    // Sub-area render: draw only a 256x256 crop (at 1x) from the centre of the image
    // into a 256x256 pixmap, using a translated transform, and compare with the
    // corresponding region of the full 1x pixmap.
    let full = {
        let w = size.width().ceil() as u32;
        let h = size.height().ceil() as u32;
        let mut pm = tiny_skia::Pixmap::new(w, h).unwrap();
        resvg::render(&tree, tiny_skia::Transform::identity(), &mut pm.as_mut());
        pm
    };
    let cw = 256u32.min(full.width());
    let ch = 256u32.min(full.height());
    let cx = (full.width() - cw) / 2;
    let cy = (full.height() - ch) / 2;
    let t0 = Instant::now();
    let mut crop = tiny_skia::Pixmap::new(cw, ch).unwrap();
    resvg::render(
        &tree,
        tiny_skia::Transform::from_translate(-(cx as f32), -(cy as f32)),
        &mut crop.as_mut(),
    );
    let sub_ms = t0.elapsed().as_secs_f64() * 1000.0;
    let mut max_diff = 0i32;
    let mut differing = 0u64;
    for y in 0..ch {
        for x in 0..cw {
            let a = full.data()[((y + cy) * full.width() + (x + cx)) as usize * 4];
            let b = crop.data()[(y * cw + x) as usize * 4];
            let d = (a as i32 - b as i32).abs();
            if d > 0 {
                differing += 1;
            }
            max_diff = max_diff.max(d);
        }
    }
    let mut full_ms = 0.0;
    {
        let t = Instant::now();
        let mut pm = tiny_skia::Pixmap::new(full.width(), full.height()).unwrap();
        resvg::render(&tree, tiny_skia::Transform::identity(), &mut pm.as_mut());
        full_ms = t.elapsed().as_secs_f64() * 1000.0;
    }
    println!(
        "  subarea {}x{} at ({},{}) sub_ms={sub_ms:.2} full_1x_ms={full_ms:.2} sub_slower_or_faster={} diff_pixels={differing} max_channel_diff={max_diff}",
        cw, ch, cx, cy, if sub_ms < full_ms { "faster" } else { "slower" }
    );
    // render_node path: render the top-level child nodes only (visible area is not culled by node).
    // Also report the tree's root children count.
    println!("  root_children={} usvg_version={}", tree.root().children().len(), "0.47.0");
    Ok(())
}

fn pdf_to_svg(pdf_path: &str, page_i: usize, out_svg: &str) -> Result<()> {
    let data = std::fs::read(pdf_path)?;
    let t0 = Instant::now();
    let pdf = hayro::hayro_syntax::Pdf::new(std::sync::Arc::new(data))
        .map_err(|e| anyhow::anyhow!("hayro Pdf::new: {e:?}"))?;
    let pages = pdf.pages();
    let page = pages.get(page_i).ok_or_else(|| anyhow::anyhow!("no page {page_i} of {}", pages.len()))?;
    let interpreter_settings = hayro::hayro_interpret::InterpreterSettings::default();
    let render_settings = hayro_svg::SvgRenderSettings {
        bg_color: [255, 255, 255, 255],
    };
    let svg = hayro_svg::convert(page, &interpreter_settings, &render_settings);
    let ms = t0.elapsed().as_secs_f64() * 1000.0;
    std::fs::write(out_svg, &svg)?;
    println!("PDF {} page {} -> {out_svg} svg_bytes={} convert_ms={:.2} pages={}", pdf_path, page_i, svg.len(), ms, pages.len());
    Ok(())
}
