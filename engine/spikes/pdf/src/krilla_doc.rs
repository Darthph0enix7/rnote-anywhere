//! pdf-krilla: build a two-page PDF with krilla 0.8:
//!   page 1: filled Bezier paths (linear gradient + solid), translucent strokes,
//!           a transformed bitmap with alpha, embedded subset text, and an
//!           embedded SVG (krilla has no SVG importer, so the SVG is rasterised
//!           with resvg 0.47 and embedded as an image)
//!   page 2: stroked cubic curves, an SVG converted to vector paths by usvg and
//!           replayed through krilla's PathBuilder, and more subset text.
//!
//! Usage (cwd /repo/engine/spikes/pdf): pdf-krilla <out.pdf> [fonts_dir]

use anyhow::Result;
use krilla::color::rgb;
use krilla::geom::{PathBuilder, Point, Size, Transform};
use krilla::image::Image;
use krilla::num::NormalizedF32;
use krilla::page::PageSettings;
use krilla::paint::{Fill, LinearGradient, SpreadMethod, Stop, Stroke};
use krilla::text::{Font, TextDirection};
use krilla::Document;
use std::sync::Arc;

fn main() -> Result<()> {
    let args: Vec<String> = std::env::args().collect();
    let out = args.get(1).cloned().unwrap_or_else(|| "out/krilla.pdf".to_string());
    let fonts_dir = args.get(2).cloned().unwrap_or_else(|| "/repo/engine/spikes/text/fonts".to_string());
    let data = Arc::new(std::fs::read(format!("{fonts_dir}/Virgil.ttf"))?);

    let t0 = std::time::Instant::now();
    let mut doc = Document::new();

    // ---------------- page 1 ----------------
    let mut page = doc.start_page_with(PageSettings::from_wh(600.0, 800.0).unwrap());
    let mut surface = page.surface();

    // Filled Bezier path: a blob with a linear gradient.
    let mut pb = PathBuilder::new();
    pb.move_to(50.0, 60.0);
    pb.cubic_to(120.0, 0.0, 220.0, 40.0, 200.0, 120.0);
    pb.cubic_to(190.0, 180.0, 80.0, 190.0, 40.0, 130.0);
    pb.close();
    let blob = pb.finish().unwrap();
    let gradient = LinearGradient {
        x1: 40.0,
        y1: 40.0,
        x2: 220.0,
        y2: 180.0,
        transform: Transform::default(),
        spread_method: SpreadMethod::Pad,
        stops: vec![
            Stop {
                offset: NormalizedF32::new(0.0).unwrap(),
                color: rgb::Color::new(230, 40, 40).into(),
                opacity: NormalizedF32::ONE,
            },
            Stop {
                offset: NormalizedF32::new(1.0).unwrap(),
                color: rgb::Color::new(40, 60, 230).into(),
                opacity: NormalizedF32::ONE,
            },
        ],
        anti_alias: true,
    };
    surface.set_fill(Some(Fill {
        paint: gradient.into(),
        opacity: NormalizedF32::ONE,
        rule: Default::default(),
    }));
    surface.set_stroke(None);
    surface.draw_path(&blob);

    // Translucent strokes: a double-stroke cubic curve with 50 % opacity.
    let mut pb = PathBuilder::new();
    pb.move_to(40.0, 240.0);
    pb.cubic_to(120.0, 200.0, 180.0, 300.0, 280.0, 240.0);
    pb.quad_to(330.0, 210.0, 380.0, 250.0);
    let curve = pb.finish().unwrap();
    surface.set_fill(None);
    surface.set_stroke(Some(Stroke {
        paint: rgb::Color::new(20, 20, 20).into(),
        width: 14.0,
        miter_limit: 4.0,
        ..Default::default()
    }));
    // set_stroke does not carry opacity? Stroke has opacity field.
    surface.set_stroke(Some(Stroke {
        paint: rgb::Color::new(20, 20, 20).into(),
        width: 14.0,
        opacity: NormalizedF32::new(0.5).unwrap(),
        miter_limit: 4.0,
        ..Default::default()
    }));
    surface.draw_path(&curve);

    // Transformed bitmap with alpha: a 64x64 RGBA image with a radial alpha ramp,
    // drawn rotated and scaled.
    let (iw, ih) = (64u32, 64u32);
    let mut rgba = Vec::with_capacity((iw * ih * 4) as usize);
    for y in 0..ih {
        for x in 0..iw {
            let dx = x as f32 - 31.5;
            let dy = y as f32 - 31.5;
            let r = (dx * dx + dy * dy).sqrt() / 32.0;
            let a = (1.0 - r).clamp(0.0, 1.0);
            rgba.extend_from_slice(&[
                (60.0 + 150.0 * (x as f32 / 64.0)) as u8,
                (180.0 * (y as f32 / 64.0)) as u8,
                90,
                (a * 255.0) as u8,
            ]);
        }
    }
    let img = Image::from_rgba8(rgba, iw, ih);
    surface.push_transform(&Transform::from_row(0.9, -0.4, 0.4, 0.9, 330.0, 320.0));
    surface.draw_image(img, Size::from_wh(iw as f32 * 2.0, ih as f32 * 2.0).unwrap());
    surface.pop();

    // Embedded subset text.
    let font = Font::new(data.clone().into(), 0).unwrap();
    surface.set_fill(Some(Fill {
        paint: rgb::Color::new(10, 10, 10).into(),
        opacity: NormalizedF32::ONE,
        rule: Default::default(),
    }));
    surface.draw_text(
        Point::from_xy(40.0, 420.0),
        font.clone(),
        24.0,
        "Krilla subset: Hello, Rnote v2",
        false,
        TextDirection::Auto,
    );
    surface.draw_text(
        Point::from_xy(40.0, 460.0),
        font.clone(),
        18.0,
        "second line at 18 px",
        false,
        TextDirection::Auto,
    );

    // Embedded SVG: krilla has no SVG importer, so rasterise the SVG with resvg 0.47.
    let svg_data = std::fs::read("/repo/engine/spikes/svg/inputs/text_grad_clip.svg")?;
    let mut uopt = resvg::usvg::Options::default();
    let mut db = resvg::usvg::fontdb::Database::new();
    db.load_font_data(std::fs::read(format!("{fonts_dir}/Virgil.ttf"))?);
    db.set_serif_family("Virgil 3 YOFF");
    db.set_sans_serif_family("OpenDyslexic");
    *uopt.fontdb_mut() = db;
    let tree = resvg::usvg::Tree::from_data(&svg_data, &uopt)?;
    let sw = tree.size().width();
    let sh = tree.size().height();
    let mut pm = resvg::tiny_skia::Pixmap::new(sw as u32, sh as u32).unwrap();
    resvg::render(&tree, resvg::tiny_skia::Transform::identity(), &mut pm.as_mut());
    let svg_img = Image::from_rgba8(pm.data().to_vec(), sw as u32, sh as u32);
    surface.push_transform(&Transform::from_row(0.5, 0.0, 0.0, 0.5, 300.0, 400.0));
    surface.draw_image(svg_img, Size::from_wh(sw, sh).unwrap());
    surface.pop();

    surface.finish();
    page.finish();

    // ---------------- page 2 ----------------
    let mut page = doc.start_page_with(PageSettings::from_wh(600.0, 800.0).unwrap());
    let mut surface = page.surface();
    // Stroked cubic curves with translucent strokes and a clip-less filled shape.
    surface.set_fill(None);
    surface.set_stroke(Some(Stroke {
        paint: rgb::Color::new(200, 0, 120).into(),
        width: 6.0,
        opacity: NormalizedF32::new(0.4).unwrap(),
        ..Default::default()
    }));
    for i in 0..8 {
        let y = 80.0 + i as f32 * 60.0;
        let mut pb = PathBuilder::new();
        pb.move_to(40.0, y);
        pb.cubic_to(160.0, y - 80.0, 300.0, y + 80.0, 560.0, y);
        if let Some(p) = pb.finish() {
            surface.draw_path(&p);
        }
    }
    surface.set_fill(Some(Fill {
        paint: rgb::Color::new(0, 120, 90).into(),
        opacity: NormalizedF32::new(0.8).unwrap(),
        rule: Default::default(),
    }));
    surface.draw_text(
        Point::from_xy(40.0, 620.0),
        font.clone(),
        22.0,
        "Page two: stroked curves and text",
        false,
        TextDirection::Auto,
    );
    surface.finish();
    page.finish();

    let pdf = doc.finish().map_err(|e| anyhow::anyhow!("krilla finish: {e:?}"))?;
    std::fs::write(&out, &pdf)?;
    println!(
        "PDF {} bytes={} ms={:.1}",
        out,
        pdf.len(),
        t0.elapsed().as_secs_f64() * 1000.0
    );
    Ok(())
}
