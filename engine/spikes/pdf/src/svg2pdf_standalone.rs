//! Standalone svg2pdf conversion of one SVG file (no pdf-writer hand work), for validation.
//! Usage: svg2pdf-standalone <in.svg> <out.pdf> [fonts_dir]
fn main() -> anyhow::Result<()> {
    let args: Vec<String> = std::env::args().collect();
    let input = args.get(1).cloned().unwrap();
    let out = args.get(2).cloned().unwrap();
    let fonts_dir = args.get(3).cloned().unwrap_or_else(|| "/repo/engine/spikes/text/fonts".to_string());
    let data = std::fs::read(&input)?;
    let mut opt = svg2pdf::usvg::Options::default();
    let mut db = svg2pdf::usvg::fontdb::Database::new();
    for f in ["Virgil.ttf", "OpenDyslexic-Regular.ttf", "GrapeNuts-Regular.ttf", "TT2020Base-Regular.ttf"] {
        if let Ok(d) = std::fs::read(format!("{fonts_dir}/{f}")) { db.load_font_data(d); }
    }
    db.set_serif_family("Virgil 3 YOFF");
    db.set_sans_serif_family("OpenDyslexic");
    *opt.fontdb_mut() = db;
    let t0 = std::time::Instant::now();
    let tree = svg2pdf::usvg::Tree::from_data(&data, &opt)?;
    let pdf = svg2pdf::to_pdf(&tree, svg2pdf::ConversionOptions::default(), svg2pdf::PageOptions::default())
        .map_err(|e| anyhow::anyhow!("{e:?}"))?;
    std::fs::write(&out, &pdf)?;
    println!("svg2pdf standalone {input} -> {out} bytes={} ms={:.1}", pdf.len(), t0.elapsed().as_secs_f64()*1000.0);
    Ok(())
}
