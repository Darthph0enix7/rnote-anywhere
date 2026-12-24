//! Writes a document in every format, for comparing with rnote-cli.

use ink_transfer::export::{self, DocFormat, DocPrefs, Look, PageFormat, PagePrefs};

fn main() -> anyhow::Result<()> {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let [fonts, output, files @ ..] = args.as_slice() else {
        anyhow::bail!("usage: export_all <font directory> <output directory> <file.rnote>...");
    };
    let mut bytes = Vec::new();
    for entry in std::fs::read_dir(fonts)? {
        let path = entry?.path();
        if path.extension().is_some_and(|e| e == "ttf") {
            bytes.push(std::fs::read(path)?);
        }
    }
    bytes.into_iter().for_each(ink_transfer::fonts::add);
    let look = Look {
        background: true,
        pattern: true,
        optimize_printing: false,
    };
    for file in files {
        let stem = std::path::Path::new(file)
            .file_stem()
            .unwrap_or_default()
            .to_string_lossy();
        let mut engine = ink_engine::Engine::default();
        let _ = engine.load_rnote(&std::fs::read(file)?)?;
        let mut report =
            |problems: Vec<String>| problems.iter().for_each(|p| println!("{stem}: {p}"));
        for (extension, export_format) in [
            ("svg", DocFormat::Svg),
            ("pdf", DocFormat::Pdf),
            ("xopp", DocFormat::Xopp),
        ] {
            let prefs = DocPrefs {
                look,
                export_format,
                page_order: Default::default(),
            };
            let out = export::document(&engine, &stem, &prefs)?;
            std::fs::write(format!("{output}/{stem}.{extension}"), out.bytes)?;
            report(out.problems);
        }
        let prefs = PagePrefs {
            look,
            export_format: PageFormat::Png,
            bitmap_scalefactor: export::BITMAP_SCALE,
            jpg_quality: 85,
            margin: 0.0,
        };
        for (i, bounds) in engine
            .pages_with_content(Default::default())
            .into_iter()
            .enumerate()
        {
            let out = export::content(&engine.area_content(bounds), &prefs)?;
            std::fs::write(format!("{output}/{stem} - page {}.png", i + 1), out.bytes)?;
            report(out.problems);
        }
    }
    Ok(())
}
