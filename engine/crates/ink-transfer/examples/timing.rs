//! Prints how long each step of an export takes.

use ink_transfer::export::{self, DocFormat, DocPrefs, Look, PageFormat, PagePrefs};
use std::time::Instant;

fn main() -> anyhow::Result<()> {
    let file = std::env::args()
        .nth(1)
        .ok_or_else(|| anyhow::anyhow!("usage: timing <file.rnote>"))?;
    let bytes = std::fs::read(file)?;
    let mut engine = ink_engine::Engine::default();
    let t = Instant::now();
    let _ = engine.load_rnote(&bytes)?;
    println!("load {:?}", t.elapsed());
    let look = Look {
        background: true,
        pattern: true,
        optimize_printing: false,
    };
    for export_format in [DocFormat::Pdf, DocFormat::Svg, DocFormat::Xopp] {
        let t = Instant::now();
        let prefs = DocPrefs {
            look,
            export_format,
            page_order: Default::default(),
        };
        let out = export::document(&engine, "t", &prefs)?;
        println!(
            "{export_format:?} {:?}, {} bytes",
            t.elapsed(),
            out.bytes.len()
        );
    }
    let pages = engine.pages_with_content(Default::default());
    for bounds in &pages[..1] {
        let t = Instant::now();
        let page = export::to_page(&engine.area_content(*bounds), look, 0.0)?;
        println!("page model {:?}", t.elapsed());
        drop(page);
        let t = Instant::now();
        let prefs = PagePrefs {
            look,
            export_format: PageFormat::Png,
            bitmap_scalefactor: 1.8,
            jpg_quality: 85,
            margin: 0.0,
        };
        export::content(&engine.area_content(*bounds), &prefs)?;
        println!("png {:?}", t.elapsed());
    }
    Ok(())
}
